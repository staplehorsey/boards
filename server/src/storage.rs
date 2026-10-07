//! Where uploaded files are kept: local disk (the default, for one server)
//! or an S3-compatible bucket (AWS S3, Cloudflare R2, Backblaze B2, MinIO…),
//! which several server processes can share. Uploads, their parts while
//! uploading, page snapshots, thumbnails and bug reports' snapshots all go
//! through here. Reads stay behind the server's access checks (assets.rs):
//! the bucket is never public and nothing links to it directly.
//!
//! Settings (docs/SERVER.md, "Uploaded files"):
//!
//! - `STORAGE_DIR` (default `data/assets`): the folder, on disk.
//! - `S3_BUCKET` switches to a bucket, with `S3_ACCESS_KEY_ID`,
//!   `S3_SECRET_ACCESS_KEY`, `S3_REGION` (default `us-east-1`; R2 takes
//!   `auto`), `S3_ENDPOINT` (default AWS's for the region; e.g.
//!   `https://<account>.r2.cloudflarestorage.com`, `https://s3.<region>.backblazeb2.com`,
//!   `http://minio:9000`), `S3_PREFIX` (a folder in the bucket, optional) and
//!   `S3_CREATE_BUCKET=1` (create the bucket at start when it's missing:
//!   development).
//!
//! Requests are signed with AWS Signature Version 4 and addressed path-style
//! (`<endpoint>/<bucket>/<key>`), which every one of those accepts.

use std::sync::OnceLock;

use anyhow::{bail, Context, Result};
use hmac::{Hmac, Mac};
use sha2::{Digest, Sha256};

pub enum Storage {
    Disk(std::path::PathBuf),
    S3(S3),
}

pub struct S3 {
    endpoint: String,
    bucket: String,
    region: String,
    access_key: String,
    secret_key: String,
    prefix: String,
    http: reqwest::Client,
}

fn var(name: &str) -> Option<String> {
    std::env::var(name).ok().filter(|v| !v.is_empty())
}

static STORAGE: OnceLock<Storage> = OnceLock::new();

/// The storage the environment configures (read once).
pub fn get() -> &'static Storage {
    STORAGE.get_or_init(|| Storage::from_env().unwrap_or_else(|e| panic!("storage settings: {e:#}")))
}

impl Storage {
    pub fn from_env() -> Result<Self> {
        match var("S3_BUCKET") {
            None => Ok(Storage::Disk(var("STORAGE_DIR").unwrap_or_else(|| "data/assets".into()).into())),
            Some(bucket) => {
                let region = var("S3_REGION").unwrap_or_else(|| "us-east-1".into());
                let endpoint = var("S3_ENDPOINT").unwrap_or_else(|| format!("https://s3.{region}.amazonaws.com"));
                Ok(Storage::S3(S3 {
                    endpoint: endpoint.trim_end_matches('/').to_string(),
                    bucket,
                    region,
                    access_key: var("S3_ACCESS_KEY_ID").context("S3_BUCKET needs S3_ACCESS_KEY_ID")?,
                    secret_key: var("S3_SECRET_ACCESS_KEY").context("S3_BUCKET needs S3_SECRET_ACCESS_KEY")?,
                    prefix: var("S3_PREFIX").map(|p| format!("{}/", p.trim_matches('/'))).unwrap_or_default(),
                    http: reqwest::Client::new(),
                }))
            }
        }
    }

    pub fn describe(&self) -> String {
        match self {
            Storage::Disk(dir) => format!("disk {}", dir.display()),
            Storage::S3(s3) => format!("s3 {}/{}/{}", s3.endpoint, s3.bucket, s3.prefix),
        }
    }

    /// At start: a bucket that should be created is (S3_CREATE_BUCKET=1), and
    /// the storage answers.
    pub async fn check(&self) -> Result<()> {
        match self {
            Storage::Disk(dir) => Ok(tokio::fs::create_dir_all(dir).await?),
            Storage::S3(s3) => {
                let res = s3.request(reqwest::Method::HEAD, "", &[]).await?;
                if res.status().is_success() {
                    return Ok(());
                }
                if res.status().as_u16() == 404 && var("S3_CREATE_BUCKET").as_deref() == Some("1") {
                    let res = s3.request(reqwest::Method::PUT, "", &[]).await?;
                    if res.status().is_success() {
                        return Ok(());
                    }
                    bail!("creating bucket {}: {}", s3.bucket, res.status());
                }
                bail!("bucket {} at {}: {}", s3.bucket, s3.endpoint, res.status())
            }
        }
    }

    /// Keeps `bytes` under `key` (an asset id, `<id>.part-N`, `reports/<id>.edn.gz`…).
    pub async fn put(&self, key: &str, bytes: &[u8]) -> Result<()> {
        check_key(key)?;
        match self {
            Storage::Disk(dir) => {
                let path = dir.join(key);
                if let Some(parent) = path.parent() {
                    tokio::fs::create_dir_all(parent).await?;
                }
                Ok(tokio::fs::write(path, bytes).await?)
            }
            Storage::S3(s3) => {
                let res = s3.request(reqwest::Method::PUT, key, bytes).await?;
                if !res.status().is_success() {
                    bail!("storing {key}: {} {}", res.status(), res.text().await.unwrap_or_default());
                }
                Ok(())
            }
        }
    }

    /// The bytes under `key`, or None.
    pub async fn read(&self, key: &str) -> Result<Option<Vec<u8>>> {
        check_key(key)?;
        match self {
            Storage::Disk(dir) => match tokio::fs::read(dir.join(key)).await {
                Ok(b) => Ok(Some(b)),
                Err(e) if e.kind() == std::io::ErrorKind::NotFound => Ok(None),
                Err(e) => Err(e.into()),
            },
            Storage::S3(s3) => {
                let res = s3.request(reqwest::Method::GET, key, &[]).await?;
                match res.status().as_u16() {
                    200 => Ok(Some(res.bytes().await?.to_vec())),
                    404 => Ok(None),
                    s => bail!("reading {key}: {s} {}", res.text().await.unwrap_or_default()),
                }
            }
        }
    }

    /// Forgets `key` (nothing when it isn't there).
    pub async fn delete(&self, key: &str) -> Result<()> {
        check_key(key)?;
        match self {
            Storage::Disk(dir) => match tokio::fs::remove_file(dir.join(key)).await {
                Err(e) if e.kind() != std::io::ErrorKind::NotFound => Err(e.into()),
                _ => Ok(()),
            },
            Storage::S3(s3) => {
                let res = s3.request(reqwest::Method::DELETE, key, &[]).await?;
                if !res.status().is_success() && res.status().as_u16() != 404 {
                    bail!("deleting {key}: {}", res.status());
                }
                Ok(())
            }
        }
    }
}

/// Keys are ours (ids and fixed names), never a path out of the folder.
fn check_key(key: &str) -> Result<()> {
    if key.is_empty() || key.starts_with('/') || key.split('/').any(|p| p.is_empty() || p == "." || p == "..")
        || !key.chars().all(|c| c.is_ascii_alphanumeric() || "-_./".contains(c))
    {
        bail!("bad storage key {key:?}");
    }
    Ok(())
}

// ---------------------------------------------------------------------------
// AWS Signature Version 4

type HmacSha256 = Hmac<Sha256>;

fn hmac(key: &[u8], data: &str) -> Vec<u8> {
    let mut mac = HmacSha256::new_from_slice(key).expect("any key length");
    mac.update(data.as_bytes());
    mac.finalize().into_bytes().to_vec()
}

fn sha256_hex(data: &[u8]) -> String {
    hex::encode(Sha256::digest(data))
}

/// URI-encodes `s` as SigV4 wants: unreserved characters stay, and `/` too
/// when `keep_slash`.
fn uri_encode(s: &str, keep_slash: bool) -> String {
    let mut out = String::new();
    for b in s.bytes() {
        match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => out.push(b as char),
            b'/' if keep_slash => out.push('/'),
            _ => out.push_str(&format!("%{b:02X}")),
        }
    }
    out
}

/// The Authorization header of a request: `method`, the path (already
/// encoded), the canonical query string, the headers to sign (lower-case
/// names, sorted), and the payload hash.
#[allow(clippy::too_many_arguments)]
pub fn authorization(method: &str, path: &str, query: &str, headers: &[(&str, &str)], payload_hash: &str,
                     amz_date: &str, region: &str, access_key: &str, secret_key: &str) -> String {
    let date = &amz_date[..8];
    let canonical_headers: String = headers.iter().map(|(k, v)| format!("{k}:{}\n", v.trim())).collect();
    let signed: Vec<&str> = headers.iter().map(|(k, _)| *k).collect();
    let signed = signed.join(";");
    let canonical = format!("{method}\n{path}\n{query}\n{canonical_headers}\n{signed}\n{payload_hash}");
    let scope = format!("{date}/{region}/s3/aws4_request");
    let to_sign = format!("AWS4-HMAC-SHA256\n{amz_date}\n{scope}\n{}", sha256_hex(canonical.as_bytes()));
    let key = hmac(&hmac(&hmac(&hmac(format!("AWS4{secret_key}").as_bytes(), date), region), "s3"), "aws4_request");
    let signature = hex::encode(hmac(&key, &to_sign));
    format!("AWS4-HMAC-SHA256 Credential={access_key}/{scope}, SignedHeaders={signed}, Signature={signature}")
}

impl S3 {
    /// A signed request for object `key` (the bucket itself when empty).
    async fn request(&self, method: reqwest::Method, key: &str, body: &[u8]) -> Result<reqwest::Response> {
        let url = url::Url::parse(&self.endpoint).context("S3_ENDPOINT")?;
        let host = match url.port() {
            Some(p) => format!("{}:{p}", url.host_str().unwrap_or_default()),
            None => url.host_str().unwrap_or_default().to_string(),
        };
        let base = url.path().trim_end_matches('/');
        let object = if key.is_empty() { String::new() } else { format!("/{}", uri_encode(&format!("{}{key}", self.prefix), true)) };
        let path = format!("{base}/{}{object}", uri_encode(&self.bucket, false));
        let amz_date = chrono::Utc::now().format("%Y%m%dT%H%M%SZ").to_string();
        let payload_hash = sha256_hex(body);
        let headers = [("host", host.as_str()), ("x-amz-content-sha256", payload_hash.as_str()), ("x-amz-date", amz_date.as_str())];
        let auth = authorization(method.as_str(), &path, "", &headers, &payload_hash, &amz_date, &self.region, &self.access_key, &self.secret_key);
        let target = format!("{}://{host}{path}", url.scheme());
        Ok(self
            .http
            .request(method, target)
            .header("x-amz-content-sha256", &payload_hash)
            .header("x-amz-date", &amz_date)
            .header("authorization", auth)
            .body(body.to_vec())
            .send()
            .await?)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// AWS's own example (S3 API reference, "Example: GET Object").
    #[test]
    fn signs_like_aws() {
        let empty = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";
        let auth = authorization(
            "GET",
            "/test.txt",
            "",
            &[("host", "examplebucket.s3.amazonaws.com"), ("range", "bytes=0-9"), ("x-amz-content-sha256", empty), ("x-amz-date", "20130524T000000Z")],
            empty,
            "20130524T000000Z",
            "us-east-1",
            "AKIAIOSFODNN7EXAMPLE",
            "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY",
        );
        assert_eq!(
            auth,
            "AWS4-HMAC-SHA256 Credential=AKIAIOSFODNN7EXAMPLE/20130524/us-east-1/s3/aws4_request, \
             SignedHeaders=host;range;x-amz-content-sha256;x-amz-date, \
             Signature=f0e8bdb87c964420e857bd35b5d6ed310bd44f0170aba48dd91039c6036bdb41"
        );
    }

    #[test]
    fn keys_stay_inside() {
        assert!(check_key("0f8fad5b-d9cb-469f-a165-70867728950e").is_ok());
        assert!(check_key("reports/0f8fad5b.edn.gz").is_ok());
        assert!(check_key("x.part-3").is_ok());
        for bad in ["", "/etc/passwd", "../x", "a/../b", "a//b", "a b", "a\\b"] {
            assert!(check_key(bad).is_err(), "{bad}");
        }
    }

    #[tokio::test]
    async fn disk_round_trip() {
        let dir = std::env::temp_dir().join(format!("boards-storage-{}", uuid::Uuid::new_v4()));
        let s = Storage::Disk(dir.clone());
        s.put("reports/a.edn.gz", b"hello").await.unwrap();
        assert_eq!(s.read("reports/a.edn.gz").await.unwrap().as_deref(), Some(&b"hello"[..]));
        s.delete("reports/a.edn.gz").await.unwrap();
        assert_eq!(s.read("reports/a.edn.gz").await.unwrap(), None);
        s.delete("reports/a.edn.gz").await.unwrap();
        let _ = std::fs::remove_dir_all(dir);
    }

    /// Against a real S3-compatible service when one is given (MinIO in
    /// deploy/docker-compose.dev.yml): S3_TEST_ENDPOINT, S3_TEST_BUCKET,
    /// S3_TEST_ACCESS_KEY_ID, S3_TEST_SECRET_ACCESS_KEY. Skipped otherwise.
    #[tokio::test]
    async fn s3_round_trip() {
        let (Some(endpoint), Some(bucket), Some(access_key), Some(secret_key)) =
            (var("S3_TEST_ENDPOINT"), var("S3_TEST_BUCKET"), var("S3_TEST_ACCESS_KEY_ID"), var("S3_TEST_SECRET_ACCESS_KEY"))
        else {
            eprintln!("s3_round_trip skipped: no S3_TEST_ENDPOINT");
            return;
        };
        let s3 = S3 { endpoint, bucket: bucket.clone(), region: var("S3_TEST_REGION").unwrap_or_else(|| "us-east-1".into()),
                      access_key, secret_key, prefix: "test/".into(), http: reqwest::Client::new() };
        // The bucket, made if missing.
        let head = s3.request(reqwest::Method::HEAD, "", &[]).await.unwrap();
        if head.status().as_u16() == 404 {
            assert!(s3.request(reqwest::Method::PUT, "", &[]).await.unwrap().status().is_success());
        }
        let s = Storage::S3(s3);
        let key = format!("{}.part-1", uuid::Uuid::new_v4());
        let bytes: Vec<u8> = (0..300_000u32).map(|i| (i % 251) as u8).collect();
        s.put(&key, &bytes).await.unwrap();
        assert_eq!(s.read(&key).await.unwrap(), Some(bytes));
        s.delete(&key).await.unwrap();
        assert_eq!(s.read(&key).await.unwrap(), None);
        s.put("reports/x y", b"").await.unwrap_err();
    }
}
