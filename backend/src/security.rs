use std::sync::OnceLock;
use std::time::{SystemTime, UNIX_EPOCH};

use argon2::password_hash::rand_core::OsRng;
use argon2::password_hash::SaltString;
use argon2::{Algorithm, Argon2, Params, PasswordHash, PasswordHasher, PasswordVerifier, Version};
use base64::{engine::general_purpose::URL_SAFE_NO_PAD, Engine};
use hmac::{Hmac, Mac};
use jsonwebtoken::{decode, encode, Algorithm as JwtAlg, DecodingKey, EncodingKey, Header, Validation};
use rand::RngCore;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use subtle::ConstantTimeEq;

use crate::config::Settings;
use crate::errors::ApiError;

/// Same cost parameters as argon2-cffi's defaults (argon2id, m=64 MiB, t=3, p=4), so hashes created by
/// either backend verify in both (verification reads the parameters from the stored hash).
fn hasher() -> Argon2<'static> {
    let params = Params::new(65536, 3, 4, None).expect("valid argon2 params");
    Argon2::new(Algorithm::Argon2id, Version::V0x13, params)
}

pub fn hash_password(password: &str) -> Result<String, ApiError> {
    let salt = SaltString::generate(&mut OsRng);
    hasher()
        .hash_password(password.as_bytes(), &salt)
        .map(|h| h.to_string())
        .map_err(|e| {
            tracing::error!("argon2 hashing failed: {e}");
            ApiError::internal()
        })
}

static DUMMY_HASH: OnceLock<String> = OnceLock::new();

/// Always performs one argon2 verification (against a dummy hash when `stored` is None) so that
/// unknown accounts and wrong passwords take the same time.
pub fn verify_password(password: &str, stored: Option<&str>) -> bool {
    let dummy = DUMMY_HASH.get_or_init(|| hash_password("dummy-password-for-timing-equalisation").unwrap_or_default());
    let target = stored.unwrap_or(dummy.as_str());
    let ok = match PasswordHash::new(target) {
        Ok(parsed) => Argon2::default().verify_password(password.as_bytes(), &parsed).is_ok(),
        Err(_) => false,
    };
    ok && stored.is_some()
}

pub async fn hash_password_async(password: String) -> Result<String, ApiError> {
    tokio::task::spawn_blocking(move || hash_password(&password))
        .await
        .map_err(|_| ApiError::internal())?
}

pub async fn verify_password_async(password: String, stored: Option<String>) -> bool {
    tokio::task::spawn_blocking(move || verify_password(&password, stored.as_deref()))
        .await
        .unwrap_or(false)
}

#[derive(Serialize, Deserialize)]
struct AccessClaims {
    sub: String,
    iat: i64,
    exp: i64,
    iss: String,
    typ: String,
    jti: String,
}

fn unix_now() -> i64 {
    SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_secs() as i64).unwrap_or(0)
}

pub fn create_access_token(user_id: &str, s: &Settings) -> Result<String, ApiError> {
    let t = unix_now();
    let claims = AccessClaims {
        sub: user_id.to_string(),
        iat: t,
        exp: t + s.access_ttl_seconds,
        iss: s.jwt_issuer.clone(),
        typ: "access".into(),
        jti: uuid::Uuid::new_v4().simple().to_string(),
    };
    encode(&Header::new(JwtAlg::HS256), &claims, &EncodingKey::from_secret(s.jwt_secret.as_bytes())).map_err(|e| {
        tracing::error!("jwt encode failed: {e}");
        ApiError::internal()
    })
}

pub fn decode_access_token(token: &str, s: &Settings) -> Result<String, ApiError> {
    let unauthorized = || ApiError::new(401, "UNAUTHORIZED");
    let mut v = Validation::new(JwtAlg::HS256);
    v.set_issuer(&[s.jwt_issuer.as_str()]);
    v.set_required_spec_claims(&["exp", "sub", "iss"]);
    v.leeway = 0;
    v.validate_aud = false;
    let data = decode::<AccessClaims>(token, &DecodingKey::from_secret(s.jwt_secret.as_bytes()), &v)
        .map_err(|_| unauthorized())?;
    if data.claims.typ != "access" {
        return Err(unauthorized());
    }
    Ok(data.claims.sub)
}

/// 32 random bytes, URL-safe base64 without padding (same shape as `secrets.token_urlsafe(32)`).
pub fn new_opaque_token() -> String {
    let mut bytes = [0u8; 32];
    rand::thread_rng().fill_bytes(&mut bytes);
    URL_SAFE_NO_PAD.encode(bytes)
}

pub fn hash_token(token: &str) -> String {
    hex::encode(Sha256::digest(token.as_bytes()))
}

pub fn hmac_code(secret: &str, phone: &str, code: &str) -> String {
    let mut mac = Hmac::<Sha256>::new_from_slice(secret.as_bytes()).expect("HMAC accepts any key length");
    mac.update(format!("{phone}:{code}").as_bytes());
    hex::encode(mac.finalize().into_bytes())
}

pub fn constant_time_eq(a: &str, b: &str) -> bool {
    a.as_bytes().ct_eq(b.as_bytes()).into()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn password_roundtrip_and_unknown_user() {
        let h = hash_password("correct horse 1").unwrap();
        assert!(h.starts_with("$argon2id$"));
        assert!(verify_password("correct horse 1", Some(&h)));
        assert!(!verify_password("wrong", Some(&h)));
        assert!(!verify_password("anything", None));
        assert!(!verify_password("anything", Some("not-a-hash")));
    }

    #[test]
    fn access_token_roundtrip() {
        let s = Settings::for_tests();
        let t = create_access_token("user-1", &s).unwrap();
        assert_eq!(decode_access_token(&t, &s).unwrap(), "user-1");
        let mut other = Settings::for_tests();
        other.jwt_secret = "y".repeat(48);
        assert_eq!(decode_access_token(&t, &other).unwrap_err().status, 401);
        assert_eq!(decode_access_token("garbage", &s).unwrap_err().status, 401);
    }

    #[test]
    fn expired_token_rejected() {
        let mut s = Settings::for_tests();
        s.access_ttl_seconds = -5;
        let t = create_access_token("u", &s).unwrap();
        assert_eq!(decode_access_token(&t, &s).unwrap_err().status, 401);
    }

    #[test]
    fn opaque_token_and_hashes() {
        let t = new_opaque_token();
        assert_eq!(t.len(), 43);
        assert_eq!(hash_token("abc"), "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        assert_eq!(hmac_code("k", "+1", "123456").len(), 64);
        assert!(constant_time_eq("a", "a") && !constant_time_eq("a", "b"));
    }
}
