use std::collections::HashMap;
use std::time::{Duration, Instant};

use jsonwebtoken::{decode, decode_header, Algorithm, DecodingKey, Validation};
use serde::Deserialize;
use serde_json::Value;
use tokio::sync::RwLock;

use crate::config::Settings;
use crate::errors::ApiError;

const CERTS_URL: &str = "https://www.googleapis.com/oauth2/v3/certs";
const ISSUERS: [&str; 2] = ["accounts.google.com", "https://accounts.google.com"];
const MIN_REFETCH: Duration = Duration::from_secs(60);

#[derive(Debug)]
pub struct SocialClaims {
    pub subject: String,
    pub email: Option<String>,
    pub name: Option<String>,
}

#[derive(Deserialize)]
struct Jwks {
    keys: Vec<JwkEntry>,
}

#[derive(Deserialize)]
struct JwkEntry {
    kid: Option<String>,
    kty: Option<String>,
    n: Option<String>,
    e: Option<String>,
}

#[derive(Deserialize)]
struct IdClaims {
    sub: Option<String>,
    email: Option<String>,
    email_verified: Option<Value>,
    name: Option<String>,
}

#[derive(Default)]
struct KeyCache {
    /// kid -> (modulus, exponent), both base64url as published by Google.
    keys: HashMap<String, (String, String)>,
    fetched_at: Option<Instant>,
    ttl: Duration,
}

impl KeyCache {
    fn fresh(&self) -> bool {
        self.fetched_at.is_some_and(|t| t.elapsed() < self.ttl)
    }
}

/// Verifies Google ID tokens (RS256) against Google's published signing keys.
pub struct GoogleVerifier {
    client_ids: Vec<String>,
    http: reqwest::Client,
    cache: RwLock<KeyCache>,
}

impl GoogleVerifier {
    pub fn new(s: &Settings) -> Self {
        let http = reqwest::Client::builder().timeout(Duration::from_secs(5)).build().unwrap_or_default();
        Self { client_ids: s.google_client_ids.clone(), http, cache: RwLock::new(KeyCache::default()) }
    }

    pub async fn verify(&self, token: &str) -> Result<SocialClaims, ApiError> {
        if self.client_ids.is_empty() {
            return Err(ApiError::new(503, "SOCIAL_NOT_CONFIGURED").message("Google sign-in is not configured on the server"));
        }
        let invalid = || ApiError::new(401, "INVALID_TOKEN");
        let header = decode_header(token).map_err(|_| invalid())?;
        if header.alg != Algorithm::RS256 {
            return Err(invalid());
        }
        let kid = header.kid.ok_or_else(invalid)?;
        let (n, e) = self.key(&kid).await?.ok_or_else(invalid)?;
        let key = DecodingKey::from_rsa_components(&n, &e).map_err(|_| invalid())?;

        let mut v = Validation::new(Algorithm::RS256);
        v.set_issuer(&ISSUERS);
        v.set_audience(&self.client_ids[..]);
        v.set_required_spec_claims(&["exp", "iss", "aud", "sub"]);
        v.leeway = 10;
        let claims = decode::<IdClaims>(token, &key, &v).map_err(|_| invalid())?.claims;

        let subject = claims.sub.filter(|s| !s.is_empty()).ok_or_else(invalid)?;
        let verified = match &claims.email_verified {
            Some(Value::Bool(b)) => *b,
            Some(Value::String(s)) => s.eq_ignore_ascii_case("true"),
            _ => false,
        };
        let email = if verified { claims.email.map(|e| e.to_lowercase()) } else { None };
        Ok(SocialClaims { subject, email, name: claims.name })
    }

    async fn key(&self, kid: &str) -> Result<Option<(String, String)>, ApiError> {
        {
            let c = self.cache.read().await;
            if c.fresh() {
                if let Some(k) = c.keys.get(kid) {
                    return Ok(Some(k.clone()));
                }
            }
        }
        let mut c = self.cache.write().await;
        let stale = !c.fresh();
        let may_refetch = c.fetched_at.map_or(true, |t| t.elapsed() > MIN_REFETCH);
        if stale || may_refetch {
            self.refresh(&mut c).await?;
        }
        Ok(c.keys.get(kid).cloned())
    }

    async fn refresh(&self, c: &mut KeyCache) -> Result<(), ApiError> {
        let fail = |what: &str, e: &dyn std::fmt::Display| {
            tracing::error!("google certs {what}: {e}");
            ApiError::internal()
        };
        let res = self.http.get(CERTS_URL).send().await.map_err(|e| fail("request failed", &e))?;
        let max_age = res
            .headers()
            .get(reqwest::header::CACHE_CONTROL)
            .and_then(|v| v.to_str().ok())
            .and_then(|v| v.split(',').map(str::trim).find_map(|d| d.strip_prefix("max-age=")))
            .and_then(|s| s.parse::<u64>().ok())
            .unwrap_or(3600);
        let jwks: Jwks = res.json().await.map_err(|e| fail("bad response", &e))?;
        c.keys = jwks
            .keys
            .into_iter()
            .filter(|k| k.kty.as_deref() == Some("RSA"))
            .filter_map(|k| Some((k.kid?, (k.n?, k.e?))))
            .collect();
        c.fetched_at = Some(Instant::now());
        c.ttl = Duration::from_secs(max_age.max(60));
        Ok(())
    }
}
