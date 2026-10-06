//! Link enrichment (the original's link service, `enrich`): the title and
//! description of the page a link points to, for the editor's link menu.
//!
//! The server fetches a URL a user typed, so it refuses anything that is not
//! a public web address: only http and https, only hosts whose every address
//! is public (no loopback, private, link-local or similar ranges), checked
//! again at each of at most 3 redirects, and the connection is pinned to the
//! address that was checked. Pages are read up to 256 KB within 5 seconds.

use std::net::{IpAddr, SocketAddr};
use std::time::Duration;

use axum::http::StatusCode;
use serde_json::{json, Value};

use crate::error::{ApiError, ApiResult};

const MAX_BYTES: usize = 256 * 1024;
const MAX_REDIRECTS: usize = 3;

fn public(ip: IpAddr) -> bool {
    match ip {
        IpAddr::V4(v) => {
            let o = v.octets();
            !(v.is_private()
                || v.is_loopback()
                || v.is_link_local()
                || v.is_broadcast()
                || v.is_unspecified()
                || v.is_multicast()
                || o[0] == 0
                || (o[0] == 100 && (64..128).contains(&o[1])) // carrier-grade NAT
                || (o[0] == 192 && o[1] == 0 && o[2] == 0)
                || (o[0] == 198 && (o[1] == 18 || o[1] == 19))
                || o[0] >= 240)
        }
        IpAddr::V6(v) => {
            if let Some(v4) = v.to_ipv4_mapped() {
                return public(IpAddr::V4(v4));
            }
            let s = v.segments();
            // An IPv4 address carried in IPv6: NAT64 (64:ff9b::/96) and the old
            // IPv4-compatible form (::a.b.c.d) reach the IPv4 address inside.
            if (s[0] == 0x64 && s[1] == 0xff9b && s[2..6] == [0; 4]) || (s[..6] == [0; 6] && (s[6] != 0 || s[7] > 1)) {
                let v4 = std::net::Ipv4Addr::new((s[6] >> 8) as u8, s[6] as u8, (s[7] >> 8) as u8, s[7] as u8);
                return public(IpAddr::V4(v4));
            }
            !(v.is_loopback()
                || v.is_unspecified()
                || v.is_multicast()
                || (s[0] & 0xfe00) == 0xfc00 // unique local
                || (s[0] & 0xffc0) == 0xfe80) // link-local
        }
    }
}

/// The page title, from `og:title` or `<title>`, and a description.
pub fn parse_page(html: &str) -> (Option<String>, Option<String>) {
    fn meta(html: &str, key: &str) -> Option<String> {
        let lower = html.to_lowercase();
        let mut from = 0;
        while let Some(i) = lower[from..].find("<meta") {
            let start = from + i;
            let end = lower[start..].find('>').map(|e| start + e)?;
            let tag = &html[start..end];
            let ltag = &lower[start..end];
            if ltag.contains(&format!("\"{key}\"")) || ltag.contains(&format!("'{key}'")) {
                if let Some(c) = ltag.find("content=") {
                    let rest = &tag[c + 8..];
                    let q = rest.chars().next()?;
                    if q == '"' || q == '\'' {
                        if let Some(e) = rest[1..].find(q) {
                            return Some(decode(&rest[1..1 + e]));
                        }
                    }
                }
            }
            from = end;
        }
        None
    }
    fn decode(s: &str) -> String {
        s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
            .split_whitespace().collect::<Vec<_>>().join(" ")
    }
    let title = meta(html, "og:title").or_else(|| {
        let lower = html.to_lowercase();
        let a = lower.find("<title")?;
        let open_end = lower[a..].find('>')? + a + 1;
        let close = lower[open_end..].find("</title")? + open_end;
        Some(decode(&html[open_end..close]))
    });
    let description = meta(html, "og:description").or_else(|| meta(html, "description"));
    let cut = |s: String, n: usize| s.chars().take(n).collect::<String>();
    (title.filter(|t| !t.is_empty()).map(|t| cut(t, 200)), description.filter(|d| !d.is_empty()).map(|d| cut(d, 400)))
}

async fn checked_addr(url: &reqwest::Url) -> ApiResult<SocketAddr> {
    let bad = || ApiError::BadRequest("that isn't a public web address".into());
    if !matches!(url.scheme(), "http" | "https") {
        return Err(bad());
    }
    let host = url.host_str().ok_or_else(bad)?;
    let port = url.port_or_known_default().ok_or_else(bad)?;
    let addrs: Vec<SocketAddr> = tokio::net::lookup_host((host, port)).await.map_err(|_| bad())?.collect();
    if addrs.is_empty() || addrs.iter().any(|a| !public(a.ip())) {
        return Err(bad());
    }
    Ok(addrs[0])
}

pub async fn enrich(url: &str) -> ApiResult<Value> {
    let mut url = reqwest::Url::parse(url.trim()).map_err(|_| ApiError::BadRequest("url: not a web address".into()))?;
    for _ in 0..=MAX_REDIRECTS {
        let addr = checked_addr(&url).await?;
        let client = reqwest::Client::builder()
            .redirect(reqwest::redirect::Policy::none())
            // A proxy would resolve the host itself, past the address checked here.
            .no_proxy()
            .timeout(Duration::from_secs(5))
            .user_agent("Mozilla/5.0 (compatible; BoardsLinkPreview/1.0)")
            .resolve(url.host_str().unwrap_or_default(), addr)
            .build()
            .map_err(|e| ApiError::Internal(e.into()))?;
        let res = client
            .get(url.clone())
            .send()
            .await
            .map_err(|_| ApiError::Coded(StatusCode::BAD_GATEWAY, "link-unreachable", "That page didn't answer.".into()))?;
        if res.status().is_redirection() {
            let next = res.headers().get("location").and_then(|l| l.to_str().ok()).and_then(|l| url.join(l).ok());
            match next {
                Some(n) => {
                    url = n;
                    continue;
                }
                None => break,
            }
        }
        let is_html = res
            .headers()
            .get("content-type")
            .and_then(|c| c.to_str().ok())
            .is_some_and(|c| c.contains("html"));
        if !res.status().is_success() || !is_html {
            return Ok(json!({ "url": url.as_str(), "title": null, "description": null }));
        }
        let mut body = Vec::new();
        let mut res = res;
        while let Ok(Some(chunk)) = res.chunk().await {
            body.extend_from_slice(&chunk);
            if body.len() >= MAX_BYTES {
                break;
            }
        }
        let (title, description) = parse_page(&String::from_utf8_lossy(&body));
        return Ok(json!({ "url": url.as_str(), "title": title, "description": description }));
    }
    Err(ApiError::Coded(StatusCode::BAD_GATEWAY, "link-unreachable", "That page redirects too much.".into()))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_public_addresses_pass() {
        for ip in ["127.0.0.1", "10.1.2.3", "192.168.0.9", "169.254.169.254", "172.16.0.1", "0.0.0.0", "100.64.0.1", "::1", "fe80::1", "fd00::1", "::ffff:127.0.0.1", "64:ff9b::a00:1", "64:ff9b::7f00:1", "::a00:1", "::7f00:1"] {
            assert!(!public(ip.parse().unwrap()), "{ip}");
        }
        for ip in ["8.8.8.8", "1.1.1.1", "2606:4700:4700::1111"] {
            assert!(public(ip.parse().unwrap()), "{ip}");
        }
    }

    #[test]
    fn titles_and_descriptions_are_read() {
        let html = "<html><head><title> My &amp; page\n</title><meta name=\"description\" content=\"About it\"></head>";
        assert_eq!(parse_page(html), (Some("My & page".into()), Some("About it".into())));
        let og = "<meta property='og:title' content='Shared title'><title>Other</title>";
        assert_eq!(parse_page(og).0.as_deref(), Some("Shared title"));
        assert_eq!(parse_page("<p>nothing</p>"), (None, None));
    }

    #[tokio::test]
    async fn private_hosts_are_refused() {
        assert!(enrich("http://127.0.0.1:1/").await.is_err());
        assert!(enrich("http://localhost/").await.is_err());
        assert!(enrich("file:///etc/passwd").await.is_err());
    }
}
