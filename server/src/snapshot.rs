//! Page snapshots (the original's link service, `snapshot`): a picture of a
//! web page for a link card, taken by a headless Chromium.
//!
//! The server loads a page a user typed, in a real browser, so the browser is
//! kept from reaching anything that is not a public web address. It is started
//! with a proxy of ours (`--proxy-server`, with loopback no longer exempt) that
//! resolves each host itself, refuses any that has a non-public address (no
//! loopback, private or link-local ranges: the same rule as `link.enrich`) and
//! connects to the address it checked, so a page cannot reach the inside
//! network by its own requests or by rebinding its name. The browser runs in
//! its own empty profile and is killed when the picture is taken or after
//! `TIMEOUT`.
//!
//! The browser is `CHROMIUM_PATH`, else `chromium`, `chromium-browser` or
//! `google-chrome` on the PATH (the Docker image has Chromium). Without one the
//! action answers 501 `snapshots-unavailable`. It is driven over the DevTools
//! protocol on a WebSocket (`--remote-debugging-port=0`).

use std::net::SocketAddr;
use std::path::PathBuf;
use std::process::Stdio;
use std::sync::OnceLock;
use std::time::Duration;

use axum::http::StatusCode;
use base64::Engine;
use futures::{SinkExt, StreamExt};
use serde_json::{json, Value};
use tokio::io::{AsyncBufReadExt, AsyncReadExt, AsyncWriteExt, BufReader};
use tokio::net::{TcpListener, TcpStream};
use tokio::process::Command;
use tokio::sync::Semaphore;
use tokio_tungstenite::tungstenite::Message;

use crate::error::{ApiError, ApiResult};
use crate::links::public;

/// How long a snapshot may take, start to end.
const TIMEOUT: Duration = Duration::from_secs(45);
/// The tallest page (in CSS pixels) a full-page snapshot reaches.
const MAX_FULL_HEIGHT: f64 = 6000.0;
/// The widest and tallest viewport that can be asked for.
const MAX_WIDTH: f64 = 2048.0;
const MAX_HEIGHT: f64 = 4096.0;
/// The biggest picture kept, in bytes (it goes into a board item as a data URI).
const MAX_IMAGE: usize = 600 * 1024;
const MOBILE_AGENT: &str = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1";

/// A snapshot taken: the picture (a data URI) and its size in pixels.
pub struct Snapshot {
    pub image: String,
    pub width: u32,
    pub height: u32,
}

/// What to take: a `width` by `height` viewport (the whole page when no
/// `height`) at `scale` device pixels per pixel, as a phone when `mobile`.
#[derive(Debug, Clone)]
pub struct Request {
    pub url: String,
    pub width: f64,
    pub height: Option<f64>,
    pub scale: f64,
    pub mobile: bool,
}

pub fn unavailable() -> ApiError {
    ApiError::Coded(StatusCode::NOT_IMPLEMENTED, "snapshots-unavailable", "This server has no browser to take page snapshots with.".into())
}

/// The browser to use, if snapshots are on: `CHROMIUM_PATH`, or with
/// `SNAPSHOTS=1` the first Chromium on `PATH`. Off otherwise (501): the browser
/// renders strangers' pages, so a deployment opts in.
pub fn browser() -> Option<PathBuf> {
    static FOUND: OnceLock<Option<PathBuf>> = OnceLock::new();
    FOUND
        .get_or_init(|| {
            if let Ok(p) = std::env::var("CHROMIUM_PATH") {
                let p = PathBuf::from(p);
                return p.exists().then_some(p);
            }
            if std::env::var("SNAPSHOTS").as_deref() != Ok("1") {
                return None;
            }
            let path = std::env::var_os("PATH")?;
            for name in ["chromium", "chromium-browser", "google-chrome", "google-chrome-stable"] {
                for dir in std::env::split_paths(&path) {
                    let candidate = dir.join(name);
                    if candidate.is_file() {
                        return Some(candidate);
                    }
                }
            }
            None
        })
        .clone()
}

// ---------------------------------------------------------------------------
// The proxy the browser goes through.

/// Addresses of `host:port` that may be connected to: none unless every one is public.
async fn checked(host: &str, port: u16, allow_private: bool) -> Option<SocketAddr> {
    let addrs: Vec<SocketAddr> = tokio::net::lookup_host((host, port)).await.ok()?.collect();
    if addrs.is_empty() || (!allow_private && addrs.iter().any(|a| !public(a.ip()))) {
        return None;
    }
    Some(addrs[0])
}

/// Where the first bytes of a request say it goes: `CONNECT host:port`, or an
/// absolute `http://` address, as (host, port, the request head rewritten for
/// the server, whether it is a tunnel).
fn parse_head(head: &[u8]) -> Option<(String, u16, Vec<u8>, bool)> {
    let text = std::str::from_utf8(head).ok()?;
    let (line, rest) = text.split_once("\r\n")?;
    let mut parts = line.split(' ');
    let method = parts.next()?;
    let target = parts.next()?;
    let version = parts.next().unwrap_or("HTTP/1.1");
    if method.eq_ignore_ascii_case("CONNECT") {
        let (host, port) = target.rsplit_once(':')?;
        let host = host.trim_start_matches('[').trim_end_matches(']');
        return Some((host.to_string(), port.parse().ok()?, Vec::new(), true));
    }
    let url = url::Url::parse(target).ok()?;
    if url.scheme() != "http" {
        return None;
    }
    let host = url.host_str()?.to_string();
    let port = url.port_or_known_default()?;
    let mut path = url.path().to_string();
    if let Some(q) = url.query() {
        path.push('?');
        path.push_str(q);
    }
    // The headers, without the proxy's own and with the connection closing after
    // this request, so every request is looked at.
    let mut out = format!("{method} {path} {version}\r\n").into_bytes();
    for header in rest.split("\r\n") {
        if header.is_empty() {
            continue;
        }
        let name = header.split(':').next().unwrap_or_default().to_ascii_lowercase();
        if matches!(name.as_str(), "proxy-connection" | "connection" | "proxy-authorization") {
            continue;
        }
        out.extend_from_slice(header.as_bytes());
        out.extend_from_slice(b"\r\n");
    }
    out.extend_from_slice(b"Connection: close\r\n\r\n");
    Some((host, port, out, false))
}

async fn serve_proxied(mut client: TcpStream, allow_private: bool) {
    // The head of the request, up to its blank line.
    let mut buf = Vec::new();
    let mut chunk = [0u8; 4096];
    let end = loop {
        if let Some(i) = buf.windows(4).position(|w| w == b"\r\n\r\n") {
            break i + 4;
        }
        if buf.len() > 32 * 1024 {
            return;
        }
        match client.read(&mut chunk).await {
            Ok(0) | Err(_) => return,
            Ok(n) => buf.extend_from_slice(&chunk[..n]),
        }
    };
    let (head, body) = buf.split_at(end);
    let Some((host, port, rewritten, tunnel)) = parse_head(head) else {
        let _ = client.write_all(b"HTTP/1.1 400 Bad Request\r\nConnection: close\r\n\r\n").await;
        return;
    };
    let Some(addr) = checked(&host, port, allow_private).await else {
        let _ = client.write_all(b"HTTP/1.1 403 Forbidden\r\nConnection: close\r\n\r\n").await;
        return;
    };
    let Ok(Ok(mut upstream)) = tokio::time::timeout(Duration::from_secs(10), TcpStream::connect(addr)).await else {
        let _ = client.write_all(b"HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\n\r\n").await;
        return;
    };
    if tunnel {
        if client.write_all(b"HTTP/1.1 200 Connection Established\r\n\r\n").await.is_err() {
            return;
        }
        // (Whatever followed the CONNECT head is the start of the tunnel.)
        if !body.is_empty() && upstream.write_all(body).await.is_err() {
            return;
        }
    } else {
        if upstream.write_all(&rewritten).await.is_err() || (!body.is_empty() && upstream.write_all(body).await.is_err()) {
            return;
        }
    }
    let _ = tokio::io::copy_bidirectional(&mut client, &mut upstream).await;
}

/// Starts the proxy on a free loopback port; it runs until the returned handle
/// is aborted.
async fn start_proxy(allow_private: bool) -> ApiResult<(SocketAddr, tokio::task::JoinHandle<()>)> {
    let listener = TcpListener::bind("127.0.0.1:0").await.map_err(|e| ApiError::Internal(e.into()))?;
    let addr = listener.local_addr().map_err(|e| ApiError::Internal(e.into()))?;
    let task = tokio::spawn(async move {
        loop {
            let Ok((stream, _)) = listener.accept().await else { return };
            tokio::spawn(async move {
                let _ = tokio::time::timeout(Duration::from_secs(120), serve_proxied(stream, allow_private)).await;
            });
        }
    });
    Ok((addr, task))
}

// ---------------------------------------------------------------------------
// The browser, over the DevTools protocol.

type Socket = tokio_tungstenite::WebSocketStream<tokio_tungstenite::MaybeTlsStream<TcpStream>>;

struct Cdp {
    ws: Socket,
    next: u64,
    session: Option<String>,
    /// Events that came while a call waited for its answer.
    events: Vec<Value>,
}

impl Cdp {
    async fn call(&mut self, method: &str, params: Value) -> ApiResult<Value> {
        self.next += 1;
        let id = self.next;
        let mut msg = json!({ "id": id, "method": method, "params": params });
        if let Some(s) = &self.session {
            msg["sessionId"] = json!(s);
        }
        self.ws.send(Message::Text(msg.to_string().into())).await.map_err(browser_error)?;
        loop {
            let v = self.read().await?;
            if v.get("id").and_then(Value::as_u64) == Some(id) {
                if let Some(e) = v.get("error") {
                    return Err(browser_error(format!("{method}: {e}")));
                }
                return Ok(v.get("result").cloned().unwrap_or(Value::Null));
            }
            self.events.push(v);
        }
    }

    async fn read(&mut self) -> ApiResult<Value> {
        loop {
            match self.ws.next().await {
                Some(Ok(Message::Text(t))) => return serde_json::from_str(t.as_str()).map_err(browser_error),
                Some(Ok(_)) => continue,
                _ => return Err(browser_error("the browser closed")),
            }
        }
    }

    /// Waits for the event `name`, for at most `within`; whether it came.
    async fn wait_event(&mut self, name: &str, within: Duration) -> bool {
        if let Some(i) = self.events.iter().position(|e| e.get("method").and_then(Value::as_str) == Some(name)) {
            self.events.remove(i);
            return true;
        }
        let deadline = tokio::time::Instant::now() + within;
        loop {
            match tokio::time::timeout_at(deadline, self.read()).await {
                Ok(Ok(v)) if v.get("method").and_then(Value::as_str) == Some(name) => return true,
                Ok(Ok(_)) => continue,
                _ => return false,
            }
        }
    }
}

fn browser_error(e: impl std::fmt::Display) -> ApiError {
    ApiError::Coded(StatusCode::BAD_GATEWAY, "snapshot-failed", format!("The page could not be pictured ({e})."))
}

fn gone(url: &str) -> ApiError {
    ApiError::Coded(StatusCode::BAD_GATEWAY, "link-unreachable", format!("{url} didn't load."))
}

async fn take(req: &Request, exe: &PathBuf, allow_private: bool) -> ApiResult<Snapshot> {
    let (proxy, proxy_task) = start_proxy(allow_private).await?;
    let dir = std::env::temp_dir().join(format!("boards-snapshot-{}", uuid::Uuid::new_v4()));
    let result = run(req, exe, proxy, &dir).await;
    proxy_task.abort();
    let _ = tokio::fs::remove_dir_all(&dir).await;
    result
}

async fn run(req: &Request, exe: &PathBuf, proxy: SocketAddr, dir: &PathBuf) -> ApiResult<Snapshot> {
    let mut cmd = Command::new(exe);
    cmd.arg("--headless")
        .arg("--disable-gpu")
        .arg("--hide-scrollbars")
        .arg("--mute-audio")
        .arg("--disable-extensions")
        .arg("--disable-dev-shm-usage")
        .arg("--disable-background-networking")
        .arg("--no-first-run")
        .arg("--no-default-browser-check")
        .arg("--remote-debugging-port=0")
        .arg(format!("--user-data-dir={}", dir.display()))
        .arg(format!("--proxy-server=http://{proxy}"))
        // (Loopback goes through the proxy too, which refuses it.)
        .arg("--proxy-bypass-list=<-loopback>")
        // Inside a container the sandbox needs privileges the container lacks.
        .arg("--no-sandbox")
        // WebRTC's UDP doesn't go through the proxy: no direct sockets at all.
        .arg("--force-webrtc-ip-handling-policy=disable_non_proxied_udp")
        .arg("--webrtc-ip-handling-policy=disable_non_proxied_udp")
        .arg("about:blank")
        .stdin(Stdio::null())
        .stdout(Stdio::null())
        .stderr(Stdio::piped())
        .kill_on_drop(true);
    let mut child = cmd.spawn().map_err(|e| ApiError::Internal(e.into()))?;
    let stderr = child.stderr.take().ok_or_else(|| browser_error("no output"))?;
    let mut lines = BufReader::new(stderr).lines();
    // "DevTools listening on ws://127.0.0.1:PORT/devtools/browser/ID"
    let ws_url = tokio::time::timeout(Duration::from_secs(15), async {
        while let Ok(Some(line)) = lines.next_line().await {
            if let Some(i) = line.find("ws://") {
                return Some(line[i..].trim().to_string());
            }
        }
        None
    })
    .await
    .ok()
    .flatten()
    .ok_or_else(|| browser_error("the browser did not start"))?;
    // (What it prints after that is read away so it never blocks.)
    tokio::spawn(async move { while let Ok(Some(_)) = lines.next_line().await {} });

    let (ws, _) = tokio_tungstenite::connect_async(ws_url.as_str()).await.map_err(browser_error)?;
    let mut cdp = Cdp { ws, next: 0, session: None, events: Vec::new() };
    let target = cdp.call("Target.createTarget", json!({ "url": "about:blank" })).await?;
    let target_id = target["targetId"].as_str().ok_or_else(|| browser_error("no page"))?.to_string();
    let attached = cdp.call("Target.attachToTarget", json!({ "targetId": target_id, "flatten": true })).await?;
    cdp.session = attached["sessionId"].as_str().map(str::to_string);
    cdp.call("Page.enable", json!({})).await?;

    let width = req.width.clamp(200.0, MAX_WIDTH).round();
    let first_height = req.height.unwrap_or(900.0).clamp(100.0, MAX_HEIGHT).round();
    let metrics = |h: f64, scale: f64| {
        json!({ "width": width, "height": h, "deviceScaleFactor": scale, "mobile": req.mobile })
    };
    cdp.call("Emulation.setDeviceMetricsOverride", metrics(first_height, req.scale)).await?;
    if req.mobile {
        cdp.call("Emulation.setUserAgentOverride", json!({ "userAgent": MOBILE_AGENT })).await?;
    }
    let nav = cdp.call("Page.navigate", json!({ "url": req.url })).await?;
    if let Some(err) = nav.get("errorText").and_then(Value::as_str) {
        return Err(gone(&format!("{} ({err})", req.url)));
    }
    cdp.wait_event("Page.loadEventFired", Duration::from_secs(20)).await;
    // Scripts that draw the page after it loaded.
    tokio::time::sleep(Duration::from_millis(800)).await;

    let height = match req.height {
        Some(_) => first_height,
        None => {
            let layout = cdp.call("Page.getLayoutMetrics", json!({})).await?;
            let h = layout["cssContentSize"]["height"].as_f64().or_else(|| layout["contentSize"]["height"].as_f64()).unwrap_or(first_height);
            h.ceil().clamp(100.0, MAX_FULL_HEIGHT)
        }
    };
    if (height - first_height).abs() > 0.5 {
        cdp.call("Emulation.setDeviceMetricsOverride", metrics(height, req.scale)).await?;
        tokio::time::sleep(Duration::from_millis(300)).await;
    }
    // The best picture that is small enough.
    let mut scale = req.scale;
    let mut quality = 82;
    for _ in 0..4 {
        let shot = cdp.call("Page.captureScreenshot", json!({ "format": "jpeg", "quality": quality })).await?;
        let data = shot["data"].as_str().ok_or_else(|| browser_error("no picture"))?;
        let bytes = base64::engine::general_purpose::STANDARD.decode(data).map_err(browser_error)?;
        if bytes.len() <= MAX_IMAGE {
            let _ = child.start_kill();
            return Ok(Snapshot {
                image: format!("data:image/jpeg;base64,{data}"),
                width: (width * scale).round() as u32,
                height: (height * scale).round() as u32,
            });
        }
        if quality > 60 {
            quality -= 20;
        } else {
            scale = (scale / 2.0).max(0.25);
            cdp.call("Emulation.setDeviceMetricsOverride", metrics(height, scale)).await?;
        }
    }
    let _ = child.start_kill();
    Err(browser_error("the picture is too big"))
}

/// Takes a snapshot of the public page `req.url`.
pub async fn snapshot(req: Request, allow_private: bool) -> ApiResult<Snapshot> {
    static LIMIT: OnceLock<Semaphore> = OnceLock::new();
    let url = reqwest::Url::parse(req.url.trim()).map_err(|_| ApiError::BadRequest("url: not a web address".into()))?;
    if !matches!(url.scheme(), "http" | "https") {
        return Err(ApiError::BadRequest("that isn't a public web address".into()));
    }
    let host = url.host_str().ok_or_else(|| ApiError::BadRequest("that isn't a public web address".into()))?;
    let port = url.port_or_known_default().unwrap_or(80);
    if checked(host, port, allow_private).await.is_none() {
        return Err(ApiError::BadRequest("that isn't a public web address".into()));
    }
    let exe = browser().ok_or_else(unavailable)?;
    let req = Request { url: url.to_string(), ..req };
    // A few at a time: a browser is big.
    let _permit = LIMIT
        .get_or_init(|| Semaphore::new(2))
        .acquire()
        .await
        .map_err(|e| ApiError::Internal(anyhow::anyhow!("{e}")))?;
    tokio::time::timeout(TIMEOUT, take(&req, &exe, allow_private))
        .await
        .map_err(|_| ApiError::Coded(StatusCode::GATEWAY_TIMEOUT, "snapshot-timeout", "The page took too long to picture.".into()))?
}

/// `{width, height, scale, mobile}` of a request, with sizes that make sense.
pub fn request_from(params: &Value) -> ApiResult<Request> {
    let url = params.get("url").and_then(Value::as_str).ok_or_else(|| ApiError::BadRequest("url: missing".into()))?.to_string();
    let num = |k: &str| params.get(k).and_then(Value::as_f64);
    let width = num("width").unwrap_or(1024.0);
    let scale = num("scale").unwrap_or(1.0);
    if !(width >= 200.0 && width <= MAX_WIDTH) || !(0.1..=3.0).contains(&scale) {
        return Err(ApiError::BadRequest("width or scale out of range".into()));
    }
    if let Some(h) = num("height") {
        if !(100.0..=MAX_HEIGHT).contains(&h) {
            return Err(ApiError::BadRequest("height out of range".into()));
        }
    }
    Ok(Request { url, width, height: num("height"), scale, mobile: params.get("mobile").and_then(Value::as_bool).unwrap_or(false) })
}

/// What `link.snapshot` answers.
pub fn answer(shot: &Snapshot) -> Value {
    json!({ "image": shot.image, "width": shot.width, "height": shot.height })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn connect_requests_name_their_host_and_port() {
        let (host, port, rest, tunnel) = parse_head(b"CONNECT example.com:443 HTTP/1.1\r\nHost: example.com:443\r\n\r\n").unwrap();
        assert_eq!((host.as_str(), port, tunnel), ("example.com", 443, true));
        assert!(rest.is_empty());
        let (host, port, _, _) = parse_head(b"CONNECT [::1]:8080 HTTP/1.1\r\n\r\n").unwrap();
        assert_eq!((host.as_str(), port), ("::1", 8080));
    }

    #[test]
    fn plain_requests_are_rewritten_for_the_server() {
        let (host, port, head, tunnel) = parse_head(
            b"GET http://example.com/a/b?c=d HTTP/1.1\r\nHost: example.com\r\nProxy-Connection: keep-alive\r\nAccept: */*\r\n\r\n",
        )
        .unwrap();
        assert_eq!((host.as_str(), port, tunnel), ("example.com", 80, false));
        let head = String::from_utf8(head).unwrap();
        assert!(head.starts_with("GET /a/b?c=d HTTP/1.1\r\n"));
        assert!(head.contains("Host: example.com\r\n") && head.contains("Accept: */*\r\n"));
        assert!(!head.to_lowercase().contains("proxy-connection"));
        assert!(head.ends_with("Connection: close\r\n\r\n"));
        assert!(parse_head(b"GET /relative HTTP/1.1\r\n\r\n").is_none());
        assert!(parse_head(b"GET ftp://example.com/ HTTP/1.1\r\n\r\n").is_none());
    }

    #[test]
    fn sizes_are_checked() {
        let ok = |v: Value| request_from(&v).is_ok();
        assert!(ok(json!({ "url": "http://a.b/", "width": 1024, "height": 768, "scale": 2 })));
        assert!(ok(json!({ "url": "http://a.b/", "width": 375, "scale": 2, "mobile": true })));
        assert!(!ok(json!({ "width": 1024 })));
        assert!(!ok(json!({ "url": "http://a.b/", "width": 100000 })));
        assert!(!ok(json!({ "url": "http://a.b/", "width": 1024, "scale": 50 })));
        assert!(!ok(json!({ "url": "http://a.b/", "width": 1024, "height": 99999 })));
    }

    #[tokio::test]
    async fn the_proxy_refuses_private_addresses() {
        let (addr, task) = start_proxy(false).await.unwrap();
        for request in [
            "CONNECT 127.0.0.1:80 HTTP/1.1\r\n\r\n",
            "GET http://127.0.0.1:1/ HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n",
            "CONNECT localhost:80 HTTP/1.1\r\n\r\n",
            "GET http://169.254.169.254/latest/meta-data/ HTTP/1.1\r\n\r\n",
            "GET http://[::1]/ HTTP/1.1\r\n\r\n",
        ] {
            let mut s = TcpStream::connect(addr).await.unwrap();
            s.write_all(request.as_bytes()).await.unwrap();
            let mut answer = String::new();
            s.read_to_string(&mut answer).await.unwrap();
            assert!(answer.starts_with("HTTP/1.1 403"), "{request:?} -> {answer:?}");
        }
        task.abort();
    }

    #[tokio::test]
    async fn the_proxy_reaches_what_is_allowed() {
        // A server on loopback, reached through a proxy that allows private addresses.
        let origin = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let origin_addr = origin.local_addr().unwrap();
        tokio::spawn(async move {
            let (mut s, _) = origin.accept().await.unwrap();
            let mut buf = [0u8; 1024];
            let n = s.read(&mut buf).await.unwrap();
            let head = String::from_utf8_lossy(&buf[..n]).into_owned();
            let body = if head.starts_with("GET /a?b=1 HTTP/1.1\r\n") && head.contains("Connection: close") { "found" } else { "wrong" };
            s.write_all(format!("HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{body}", body.len()).as_bytes()).await.unwrap();
        });
        let (addr, task) = start_proxy(true).await.unwrap();
        let mut s = TcpStream::connect(addr).await.unwrap();
        s.write_all(format!("GET http://{origin_addr}/a?b=1 HTTP/1.1\r\nHost: {origin_addr}\r\n\r\n").as_bytes()).await.unwrap();
        let mut answer = String::new();
        s.read_to_string(&mut answer).await.unwrap();
        assert!(answer.starts_with("HTTP/1.1 200") && answer.ends_with("found"), "{answer:?}");
        task.abort();
    }

    #[tokio::test]
    async fn private_pages_are_refused_before_a_browser_starts() {
        let r = snapshot(Request { url: "http://127.0.0.1:9/".into(), width: 1024.0, height: None, scale: 1.0, mobile: false }, false).await;
        assert!(matches!(r, Err(ApiError::BadRequest(_))));
        let r = snapshot(Request { url: "file:///etc/passwd".into(), width: 1024.0, height: None, scale: 1.0, mobile: false }, false).await;
        assert!(matches!(r, Err(ApiError::BadRequest(_))));
    }

    /// A page served on loopback, pictured by the real browser (when there is one).
    #[tokio::test]
    async fn a_page_is_pictured_by_the_browser() {
        if browser().is_none() {
            eprintln!("no browser: skipped");
            return;
        }
        let origin = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = origin.local_addr().unwrap();
        tokio::spawn(async move {
            loop {
                let Ok((mut s, _)) = origin.accept().await else { return };
                tokio::spawn(async move {
                    let mut buf = [0u8; 2048];
                    let _ = s.read(&mut buf).await;
                    let body = "<html><body style='margin:0'><div style='height:1500px;background:#e11'></div></body></html>";
                    let _ = s
                        .write_all(format!("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{body}", body.len()).as_bytes())
                        .await;
                });
            }
        });
        let url = format!("http://{addr}/");
        // Allowed to reach loopback (a test server), a viewport of its own size.
        let shot = snapshot(Request { url: url.clone(), width: 600.0, height: Some(400.0), scale: 1.0, mobile: false }, true).await.unwrap();
        assert_eq!((shot.width, shot.height), (600, 400));
        assert!(shot.image.starts_with("data:image/jpeg;base64,"));
        // The whole page, at twice the pixels.
        let full = snapshot(Request { url, width: 600.0, height: None, scale: 2.0, mobile: false }, true).await.unwrap();
        assert_eq!((full.width, full.height), (1200, 3000));
        // Not allowed to reach it (the normal setting): refused before the browser starts.
        let refused = snapshot(Request { url: format!("http://{addr}/"), width: 600.0, height: None, scale: 1.0, mobile: false }, false).await;
        assert!(matches!(refused, Err(ApiError::BadRequest(_))));
    }
}
