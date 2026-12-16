//! Minimal S3 client for MinIO: path-style URLs and AWS Signature V4. Only what this backend needs.
//!
//! Object keys:
//!   `<user id>/<kind>.<jpg|png>`                  profile, cover, logo, label
//!   `<partner id>/posts/<post id>/<media id>.<ext>`
//!   `<partner id>/showcase/<image id>.jpg`

use std::path::Path;
use std::time::Duration;

use hmac::{Hmac, Mac};
use regex::Regex;
use reqwest::{header, Body, Client, Method, Response, StatusCode, Url};
use sha2::{Digest, Sha256};
use tokio_util::io::ReaderStream;

use crate::config::Settings;
use crate::errors::ApiError;

const UNSIGNED: &str = "UNSIGNED-PAYLOAD";

pub struct ObjectInfo {
    pub size: u64,
    pub etag: String,
    pub last_modified: Option<String>,
}

pub struct Storage {
    http: Client,
    endpoint: String,
    bucket: String,
    region: String,
    access_key: String,
    secret_key: String,
}

fn fail(what: &str, detail: impl std::fmt::Display) -> ApiError {
    tracing::error!("object storage {what} failed: {detail}");
    ApiError::internal()
}

/// RFC 3986 encoding as SigV4 requires it.
fn encode(value: &str, keep_slash: bool) -> String {
    value
        .bytes()
        .map(|b| match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'.' | b'_' | b'~' => (b as char).to_string(),
            b'/' if keep_slash => "/".to_string(),
            _ => format!("%{b:02X}"),
        })
        .collect()
}

fn hmac_sha256(key: &[u8], data: &str) -> Vec<u8> {
    let mut mac = Hmac::<Sha256>::new_from_slice(key).expect("HMAC accepts any key length");
    mac.update(data.as_bytes());
    mac.finalize().into_bytes().to_vec()
}

impl Storage {
    pub fn new(s: &Settings) -> Self {
        Self {
            http: Client::builder().connect_timeout(Duration::from_secs(5)).build().expect("HTTP client"),
            endpoint: s.s3_endpoint.trim_end_matches('/').to_string(),
            bucket: s.s3_bucket.clone(),
            region: s.s3_region.clone(),
            access_key: s.s3_access_key.clone(),
            secret_key: s.s3_secret_key.clone(),
        }
    }

    /// Sends one signed request. `key` empty = the bucket itself. `query` must be sorted by name.
    async fn send(
        &self,
        method: Method,
        key: &str,
        query: &[(&str, &str)],
        range: Option<(u64, u64)>,
        body: Option<(Body, u64)>,
        content_type: Option<&str>,
    ) -> Result<Response, ApiError> {
        let mut path = format!("/{}", self.bucket);
        if !key.is_empty() {
            path.push('/');
            path.push_str(&encode(key, true));
        }
        let query = query.iter().map(|(k, v)| format!("{}={}", encode(k, false), encode(v, false))).collect::<Vec<_>>().join("&");
        let mut url = format!("{}{path}", self.endpoint);
        if !query.is_empty() {
            url = format!("{url}?{query}");
        }
        let url = Url::parse(&url).map_err(|e| fail("URL", e))?;
        let mut host = url.host_str().unwrap_or_default().to_string();
        if let Some(port) = url.port() {
            host = format!("{host}:{port}");
        }

        let amz_date = chrono::Utc::now().format("%Y%m%dT%H%M%SZ").to_string();
        let day = &amz_date[..8];
        let signed = "host;x-amz-content-sha256;x-amz-date";
        let canonical = format!(
            "{method}\n{path}\n{query}\nhost:{host}\nx-amz-content-sha256:{UNSIGNED}\nx-amz-date:{amz_date}\n\n{signed}\n{UNSIGNED}"
        );
        let scope = format!("{day}/{}/s3/aws4_request", self.region);
        let to_sign = format!("AWS4-HMAC-SHA256\n{amz_date}\n{scope}\n{}", hex::encode(Sha256::digest(canonical.as_bytes())));
        let mut k = hmac_sha256(format!("AWS4{}", self.secret_key).as_bytes(), day);
        for part in [self.region.as_str(), "s3", "aws4_request"] {
            k = hmac_sha256(&k, part);
        }
        let signature = hex::encode(hmac_sha256(&k, &to_sign));
        let authorization =
            format!("AWS4-HMAC-SHA256 Credential={}/{scope}, SignedHeaders={signed}, Signature={signature}", self.access_key);

        let mut req = self
            .http
            .request(method, url)
            .header(header::AUTHORIZATION, authorization)
            .header("x-amz-content-sha256", UNSIGNED)
            .header("x-amz-date", amz_date);
        if let Some((start, end)) = range {
            req = req.header(header::RANGE, format!("bytes={start}-{end}"));
        }
        if let Some(t) = content_type {
            req = req.header(header::CONTENT_TYPE, t);
        }
        if let Some((body, len)) = body {
            req = req.header(header::CONTENT_LENGTH, len).body(body);
        }
        req.send().await.map_err(|e| fail("request", e))
    }

    fn check(res: Response, what: &str) -> Result<Response, ApiError> {
        if res.status().is_success() {
            Ok(res)
        } else {
            Err(fail(what, res.status()))
        }
    }

    /// Creates the bucket if it is missing. Also proves at startup that MinIO is up and the keys work.
    pub async fn ensure_bucket(&self) -> Result<(), String> {
        let err = |_: ApiError| format!("cannot reach MinIO at {}", self.endpoint);
        let head = self.send(Method::HEAD, "", &[], None, None, None).await.map_err(err)?;
        if head.status().is_success() {
            return Ok(());
        }
        if head.status() != StatusCode::NOT_FOUND {
            return Err(format!("MinIO refused access to bucket '{}': HTTP {} (check S3_ACCESS_KEY / S3_SECRET_KEY)", self.bucket, head.status()));
        }
        let made = self.send(Method::PUT, "", &[], None, Some((Body::from(Vec::new()), 0)), None).await.map_err(err)?;
        // 409: another instance created it in the meantime.
        if made.status().is_success() || made.status() == StatusCode::CONFLICT {
            Ok(())
        } else {
            Err(format!("cannot create bucket '{}': HTTP {}", self.bucket, made.status()))
        }
    }

    pub async fn put(&self, key: &str, bytes: Vec<u8>, content_type: &str) -> Result<(), ApiError> {
        let len = bytes.len() as u64;
        let res = self.send(Method::PUT, key, &[], None, Some((Body::from(bytes), len)), Some(content_type)).await?;
        Self::check(res, "upload").map(|_| ())
    }

    /// Streams a file from disk, so a large video is never held in memory.
    pub async fn put_file(&self, key: &str, path: &Path, len: u64, content_type: &str) -> Result<(), ApiError> {
        let file = tokio::fs::File::open(path).await.map_err(|e| fail("open", e))?;
        let body = Body::wrap_stream(ReaderStream::new(file));
        let res = self.send(Method::PUT, key, &[], None, Some((body, len)), Some(content_type)).await?;
        Self::check(res, "upload").map(|_| ())
    }

    /// `None` when the object does not exist.
    pub async fn head(&self, key: &str) -> Result<Option<ObjectInfo>, ApiError> {
        let res = self.send(Method::HEAD, key, &[], None, None, None).await?;
        if res.status() == StatusCode::NOT_FOUND {
            return Ok(None);
        }
        let res = Self::check(res, "stat")?;
        let text = |name: header::HeaderName| res.headers().get(name).and_then(|v| v.to_str().ok()).map(str::to_owned);
        Ok(Some(ObjectInfo {
            size: text(header::CONTENT_LENGTH).and_then(|v| v.parse().ok()).ok_or_else(|| fail("stat", "no length"))?,
            etag: text(header::ETAG).unwrap_or_default(),
            last_modified: text(header::LAST_MODIFIED),
        }))
    }

    /// The object (or the inclusive byte range of it) as a streaming response.
    pub async fn get(&self, key: &str, range: Option<(u64, u64)>) -> Result<Response, ApiError> {
        let res = self.send(Method::GET, key, &[], range, None, None).await?;
        if res.status() == StatusCode::NOT_FOUND {
            return Err(ApiError::new(404, "NOT_FOUND"));
        }
        Self::check(res, "download")
    }

    pub async fn delete(&self, key: &str) -> Result<(), ApiError> {
        let res = self.send(Method::DELETE, key, &[], None, None, None).await?;
        Self::check(res, "delete").map(|_| ())
    }

    /// Deletes every object under `prefix`, which must end in `/`.
    pub async fn delete_prefix(&self, prefix: &str) -> Result<(), ApiError> {
        debug_assert!(prefix.ends_with('/'));
        let key_tag = Regex::new("<Key>([^<]+)</Key>").expect("valid regex");
        let mut previous: Vec<String> = Vec::new();
        loop {
            // Listing returns at most 1000 keys, so repeat until nothing is left.
            let res = self.send(Method::GET, "", &[("list-type", "2"), ("prefix", prefix)], None, None, None).await?;
            let xml = Self::check(res, "list")?.text().await.map_err(|e| fail("list", e))?;
            let keys: Vec<String> = key_tag.captures_iter(&xml).map(|c| c[1].to_string()).collect();
            if keys.is_empty() {
                return Ok(());
            }
            if keys == previous {
                return Err(fail("delete", "objects are still listed after deleting them"));
            }
            for key in &keys {
                self.delete(key).await?;
            }
            previous = keys;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn sigv4_encoding() {
        assert_eq!(encode("a/b c.jpg", true), "a/b%20c.jpg");
        assert_eq!(encode("a/b/", false), "a%2Fb%2F");
    }
}
