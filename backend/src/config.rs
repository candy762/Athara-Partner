use std::env;

use base64::{engine::general_purpose::URL_SAFE_NO_PAD, Engine};
use rand::RngCore;

const DEV_DATABASE_URL: &str = "postgres://app:app@127.0.0.1:5432/app";

#[derive(Debug, Clone)]
pub struct Settings {
    pub env: String,
    pub database_url: String,
    pub s3_endpoint: String,
    pub s3_bucket: String,
    pub s3_region: String,
    pub s3_access_key: String,
    pub s3_secret_key: String,
    pub public_base_url: String,
    pub jwt_secret: String,
    pub jwt_issuer: String,
    pub access_ttl_seconds: i64,
    pub refresh_ttl_days: i64,
    pub refresh_reuse_grace_seconds: i64,
    pub google_client_ids: Vec<String>,
    pub require_phone_verification_signup: bool,
    pub otp_sender: String,
    pub otp_ttl_seconds: i64,
    /// Globe Labs SMS (OTP_SENDER=globelabs): shortcode suffix, optional app/subscriber token, API host.
    pub globelabs_shortcode: String,
    pub globelabs_access_token: Option<String>,
    pub globelabs_base_url: String,
    pub trust_proxy: bool,
    pub max_photo_bytes: usize,
    pub max_post_media: usize,
    pub max_post_video_bytes: usize,
    pub max_post_request_bytes: usize,
    pub tombstone_retention_days: i64,
    pub test_starting_balance_minor: i64,
    pub test_balance_enabled: bool,
    pub proximity_nonce_ttl_seconds: i64,
    pub proximity_nonce_grace_seconds: i64,
    pub proximity_intent_ttl_seconds: i64,
    pub proximity_claim_ttl_seconds: i64,
    pub proximity_rssi_near_dbm: i64,
    pub proximity_rssi_floor_dbm: i64,
    pub proximity_rssi_disagree_db: i64,
    pub proximity_max_amount_minor: i64,
    pub proximity_reduced_max_amount_minor: i64,
    pub proximity_daily_cap_minor: i64,
    pub proximity_reduced_daily_cap_minor: i64,
    pub bind_addr: String,
}

impl Settings {
    pub fn is_production(&self) -> bool {
        self.env == "production"
    }

    pub fn from_env() -> Result<Self, String> {
        let env_name = env::var("APP_ENV").unwrap_or_else(|_| "development".into()).trim().to_lowercase();
        let mut secret = env::var("JWT_SECRET").unwrap_or_default();
        if secret.chars().count() < 32 {
            if env_name == "production" {
                return Err("JWT_SECRET must be set to at least 32 characters in production".into());
            }
            let mut bytes = [0u8; 48];
            rand::thread_rng().fill_bytes(&mut bytes);
            secret = URL_SAFE_NO_PAD.encode(bytes);
            tracing::warn!("JWT_SECRET not set: using a random one. All tokens become invalid on restart.");
        }
        let public = env::var("PUBLIC_BASE_URL").unwrap_or_else(|_| "http://10.0.2.2:8080".into());
        let public = public.trim_end_matches('/').to_string();
        if env_name == "production" && !public.starts_with("https://") {
            return Err("PUBLIC_BASE_URL must be https in production".into());
        }
        Ok(Self {
            database_url: database_url(&env_name)?,
            s3_endpoint: env_or("S3_ENDPOINT", "http://127.0.0.1:9000"),
            s3_bucket: env_or("S3_BUCKET", "athara-media"),
            s3_region: env_or("S3_REGION", "us-east-1"),
            s3_access_key: s3_secret("S3_ACCESS_KEY", &env_name)?,
            s3_secret_key: s3_secret("S3_SECRET_KEY", &env_name)?,
            public_base_url: public,
            jwt_secret: secret,
            jwt_issuer: env::var("JWT_ISSUER").unwrap_or_else(|_| "app-backend".into()),
            access_ttl_seconds: env_int("ACCESS_TTL_SECONDS", 900)?,
            refresh_ttl_days: env_int("REFRESH_TTL_DAYS", 60)?,
            refresh_reuse_grace_seconds: env_int("REFRESH_REUSE_GRACE_SECONDS", 30)?,
            google_client_ids: env::var("GOOGLE_CLIENT_IDS")
                .unwrap_or_default()
                .split(',')
                .map(|x| x.trim().to_string())
                .filter(|x| !x.is_empty())
                .collect(),
            require_phone_verification_signup: env_bool("REQUIRE_PHONE_VERIFICATION_SIGNUP", false),
            otp_sender: env::var("OTP_SENDER").unwrap_or_else(|_| "console".into()).trim().to_lowercase(),
            otp_ttl_seconds: env_int("OTP_TTL_SECONDS", 300)?,
            globelabs_shortcode: env::var("GLOBELABS_SHORTCODE").unwrap_or_default().trim().to_string(),
            globelabs_access_token: env::var("GLOBELABS_ACCESS_TOKEN").ok().map(|v| v.trim().to_string()).filter(|v| !v.is_empty()),
            globelabs_base_url: env::var("GLOBELABS_BASE_URL")
                .unwrap_or_else(|_| "https://devapi.globelabs.com.ph".into())
                .trim()
                .trim_end_matches('/')
                .to_string(),
            trust_proxy: env_bool("TRUST_PROXY", false),
            max_photo_bytes: env_int("MAX_PHOTO_BYTES", 8 * 1024 * 1024)?.max(0) as usize,
            max_post_media: env_int("MAX_POST_MEDIA", 30)?.max(0) as usize,
            max_post_video_bytes: env_int("MAX_POST_VIDEO_BYTES", 100 * 1024 * 1024)?.max(0) as usize,
            max_post_request_bytes: env_int("MAX_POST_REQUEST_BYTES", 250 * 1024 * 1024)?.max(0) as usize,
            tombstone_retention_days: env_int("TOMBSTONE_RETENTION_DAYS", 90)?,
            test_starting_balance_minor: env_int("TEST_STARTING_BALANCE_MINOR", if env_name == "production" { 0 } else { 10_000 })?,
            test_balance_enabled: env_bool("TEST_BALANCE_ENABLED", env_name != "production"),
            proximity_nonce_ttl_seconds: env_int("PROXIMITY_NONCE_TTL_SECONDS", 15)?,
            proximity_nonce_grace_seconds: env_int("PROXIMITY_NONCE_GRACE_SECONDS", 10)?,
            proximity_intent_ttl_seconds: env_int("PROXIMITY_INTENT_TTL_SECONDS", 45)?,
            proximity_claim_ttl_seconds: env_int("PROXIMITY_CLAIM_TTL_SECONDS", 60)?,
            proximity_rssi_near_dbm: env_int("PROXIMITY_RSSI_NEAR_DBM", -58)?,
            proximity_rssi_floor_dbm: env_int("PROXIMITY_RSSI_FLOOR_DBM", -72)?,
            proximity_rssi_disagree_db: env_int("PROXIMITY_RSSI_DISAGREE_DB", 15)?,
            proximity_max_amount_minor: env_int("PROXIMITY_MAX_AMOUNT_MINOR", 500_000)?,
            proximity_reduced_max_amount_minor: env_int("PROXIMITY_REDUCED_MAX_AMOUNT_MINOR", 50_000)?,
            proximity_daily_cap_minor: env_int("PROXIMITY_DAILY_CAP_MINOR", 2_000_000)?,
            proximity_reduced_daily_cap_minor: env_int("PROXIMITY_REDUCED_DAILY_CAP_MINOR", 200_000)?,
            bind_addr: env::var("BIND_ADDR").unwrap_or_else(|_| "0.0.0.0:8080".into()),
            env: env_name,
        })
    }

    /// Development settings with a fixed secret. Used by unit tests and by `tests/*.rs`.
    #[doc(hidden)]
    pub fn for_tests() -> Self {
        Self {
            env: "development".into(),
            database_url: DEV_DATABASE_URL.into(),
            s3_endpoint: env_or("S3_ENDPOINT", "http://127.0.0.1:9000"),
            s3_bucket: env_or("S3_BUCKET_TEST", "athara-test"),
            s3_region: "us-east-1".into(),
            s3_access_key: env_or("S3_ACCESS_KEY", "minioadmin"),
            s3_secret_key: env_or("S3_SECRET_KEY", "minioadmin"),
            public_base_url: "http://localhost:8080".into(),
            jwt_secret: "x".repeat(48),
            jwt_issuer: "app-backend".into(),
            access_ttl_seconds: 900,
            refresh_ttl_days: 60,
            refresh_reuse_grace_seconds: 30,
            google_client_ids: vec![],
            require_phone_verification_signup: false,
            otp_sender: "console".into(),
            otp_ttl_seconds: 300,
            globelabs_shortcode: String::new(),
            globelabs_access_token: None,
            globelabs_base_url: "https://devapi.globelabs.com.ph".into(),
            trust_proxy: false,
            max_photo_bytes: 8 * 1024 * 1024,
            max_post_media: 30,
            max_post_video_bytes: 100 * 1024 * 1024,
            max_post_request_bytes: 250 * 1024 * 1024,
            tombstone_retention_days: 90,
            test_starting_balance_minor: 10_000,
            test_balance_enabled: true,
            proximity_nonce_ttl_seconds: 15,
            proximity_nonce_grace_seconds: 10,
            proximity_intent_ttl_seconds: 45,
            proximity_claim_ttl_seconds: 60,
            proximity_rssi_near_dbm: -58,
            proximity_rssi_floor_dbm: -72,
            proximity_rssi_disagree_db: 15,
            proximity_max_amount_minor: 500_000,
            proximity_reduced_max_amount_minor: 50_000,
            proximity_daily_cap_minor: 2_000_000,
            proximity_reduced_daily_cap_minor: 200_000,
            bind_addr: "127.0.0.1:0".into(),
        }
    }
}

fn env_or(name: &str, default: &str) -> String {
    env::var(name).ok().map(|v| v.trim().to_string()).filter(|v| !v.is_empty()).unwrap_or_else(|| default.into())
}

/// MinIO's built-in `minioadmin` is accepted in development only.
fn s3_secret(name: &str, env_name: &str) -> Result<String, String> {
    let value = env_or(name, "");
    match (value.is_empty(), env_name) {
        (false, _) => Ok(value),
        (true, "production") => Err(format!("{name} must be set in production")),
        (true, _) => Ok("minioadmin".into()),
    }
}

fn env_bool(name: &str, default: bool) -> bool {
    match env::var(name) {
        Ok(v) => matches!(v.trim().to_lowercase().as_str(), "1" | "true" | "yes" | "on"),
        Err(_) => default,
    }
}

fn env_int(name: &str, default: i64) -> Result<i64, String> {
    match env::var(name) {
        Ok(v) if !v.is_empty() => v.trim().parse().map_err(|_| format!("{name} must be an integer")),
        _ => Ok(default),
    }
}

fn database_url(env_name: &str) -> Result<String, String> {
    let raw = env::var("DATABASE_URL").unwrap_or_default();
    let raw = raw.trim();
    if raw.is_empty() {
        if env_name == "production" {
            return Err("DATABASE_URL must be set in production (postgresql://user:password@host:5432/dbname)".into());
        }
        return Ok(DEV_DATABASE_URL.into());
    }
    for prefix in ["postgresql+psycopg://", "postgres://", "postgresql://"] {
        if let Some(rest) = raw.strip_prefix(prefix) {
            return Ok(format!("postgres://{rest}"));
        }
    }
    Err("DATABASE_URL must be a PostgreSQL URL, e.g. postgresql://user:password@host:5432/dbname".into())
}
