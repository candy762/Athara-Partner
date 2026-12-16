use rand::Rng;
use sqlx::{PgConnection, PgPool};

use crate::config::Settings;
use crate::db::now;
use crate::errors::ApiError;
use crate::models::PhoneCode;
use crate::otp::OtpSender;
use crate::security::{constant_time_eq, hash_token, hmac_code, new_opaque_token};

const RESEND_AFTER: i64 = 30;
const MAX_SENDS_PER_HOUR: i32 = 5;
const MAX_ATTEMPTS: i32 = 5;
const PROOF_TTL: i64 = 600;

pub async fn send_code(pool: &PgPool, s: &Settings, sender: &dyn OtpSender, phone: &str) -> Result<(), ApiError> {
    let t = now();
    let code = format!("{:06}", rand::thread_rng().gen_range(0..1_000_000u32));
    let mut tx = pool.begin().await?;
    let row = sqlx::query_as::<_, PhoneCode>("SELECT * FROM phone_codes WHERE phone = $1 FOR UPDATE")
        .bind(phone)
        .fetch_optional(&mut *tx)
        .await?;
    let (mut count, mut window) = (1i32, t);
    if let Some(row) = row {
        if t - row.sent_at < RESEND_AFTER {
            return Err(ApiError::new(429, "RATE_LIMITED").header("retry-after", RESEND_AFTER.to_string()));
        }
        if t - row.window_start < 3600 {
            if row.send_count >= MAX_SENDS_PER_HOUR {
                return Err(ApiError::new(429, "RATE_LIMITED").header("retry-after", "3600".into()));
            }
            count = row.send_count + 1;
            window = row.window_start;
        }
    }
    sqlx::query(
        "INSERT INTO phone_codes (phone, code_hash, expires_at, attempts, sent_at, send_count, window_start) \
         VALUES ($1,$2,$3,0,$4,$5,$6) \
         ON CONFLICT (phone) DO UPDATE SET code_hash = EXCLUDED.code_hash, expires_at = EXCLUDED.expires_at, \
         attempts = 0, sent_at = EXCLUDED.sent_at, send_count = EXCLUDED.send_count, window_start = EXCLUDED.window_start",
    )
    .bind(phone)
    .bind(hmac_code(&s.jwt_secret, phone, &code))
    .bind(t + s.otp_ttl_seconds)
    .bind(t)
    .bind(count)
    .bind(window)
    .execute(&mut *tx)
    .await?;
    tx.commit().await?;
    sender.send(phone, &code).await.map_err(|e| {
        tracing::error!("sms send failed: {e}");
        ApiError::new(502, "SMS_FAILED")
    })
}

/// Returns a single-use verification token, or None when the code is wrong/expired/locked.
pub async fn verify_code(pool: &PgPool, s: &Settings, phone: &str, code: &str) -> Result<Option<String>, ApiError> {
    let t = now();
    let mut tx = pool.begin().await?;
    let row = sqlx::query_as::<_, PhoneCode>("SELECT * FROM phone_codes WHERE phone = $1 FOR UPDATE")
        .bind(phone)
        .fetch_optional(&mut *tx)
        .await?;
    let Some(row) = row else { return Ok(None) };
    if row.expires_at < t || row.attempts >= MAX_ATTEMPTS {
        return Ok(None);
    }
    if !constant_time_eq(&row.code_hash, &hmac_code(&s.jwt_secret, phone, code.trim())) {
        sqlx::query("UPDATE phone_codes SET attempts = attempts + 1 WHERE phone = $1")
            .bind(phone)
            .execute(&mut *tx)
            .await?;
        tx.commit().await?;
        return Ok(None);
    }
    sqlx::query("DELETE FROM phone_codes WHERE phone = $1").bind(phone).execute(&mut *tx).await?;
    let token = new_opaque_token();
    sqlx::query("INSERT INTO phone_proofs (token_hash, phone, expires_at) VALUES ($1,$2,$3)")
        .bind(hash_token(&token))
        .bind(phone)
        .bind(t + PROOF_TTL)
        .execute(&mut *tx)
        .await?;
    tx.commit().await?;
    Ok(Some(token))
}

/// Burns a verification token for `phone`. Call inside the transaction that depends on the proof.
pub async fn consume_proof(conn: &mut PgConnection, token: Option<&str>, phone: Option<&str>) -> Result<(), ApiError> {
    let (Some(token), Some(phone)) = (token.filter(|t| !t.is_empty()), phone.filter(|p| !p.is_empty())) else {
        return Err(ApiError::new(403, "VERIFICATION_REQUIRED"));
    };
    let t = now();
    let res = sqlx::query(
        "UPDATE phone_proofs SET used_at = $1 WHERE token_hash = $2 AND phone = $3 AND used_at IS NULL AND expires_at >= $1",
    )
    .bind(t)
    .bind(hash_token(token))
    .bind(phone)
    .execute(conn)
    .await?;
    if res.rows_affected() != 1 {
        return Err(ApiError::new(403, "VERIFICATION_REQUIRED"));
    }
    Ok(())
}
