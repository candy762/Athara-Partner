//! Tap-to-pay proximity sessions — port of `backend/app/proximity.py`.
//!
//! Flow: a PARTNER account shows a rotating beacon (`handle` + one-time `nonce`); a PERSONAL account creates an
//! intent from it (CREATED), the merchant claims it (CLAIMED, proximity verdict from both signal strengths) and
//! accepts it (COMPLETED, money moves). Either side can cancel; unclaimed/unaccepted intents expire.

use base64::{engine::general_purpose::URL_SAFE_NO_PAD, Engine};
use hmac::{Hmac, Mac};
use rand::RngCore;
use regex::Regex;
use serde_json::{json, Map, Value};
use sha2::Sha256;
use sqlx::{PgConnection, PgPool};
use std::sync::LazyLock;

use crate::config::Settings;
use crate::db::now;
use crate::errors::ApiError;
use crate::models::User;
use crate::payments::{lock_wallet, settle_transfer, CURRENCY};
use crate::proximity_rules::{self as rules, Thresholds};
use crate::security::hash_token;
use crate::users;

const DAY: i64 = 86_400;

static HANDLE_RE: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"^[A-Za-z0-9_-]{8}$").expect("valid regex"));
static NONCE_RE: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"^[A-Za-z0-9_-]{11}$").expect("valid regex"));
static BEACON_RE: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"^[A-Za-z0-9_-]{16}$").expect("valid regex"));

fn is_open(status: &str) -> bool {
    status == "CREATED" || status == "CLAIMED"
}

fn b64(raw: &[u8]) -> String {
    URL_SAFE_NO_PAD.encode(raw)
}

fn random_b64(n: usize) -> String {
    let mut bytes = vec![0u8; n];
    rand::thread_rng().fill_bytes(&mut bytes);
    b64(&bytes)
}

fn thresholds(s: &Settings) -> Thresholds {
    Thresholds { near_dbm: s.proximity_rssi_near_dbm, floor_dbm: s.proximity_rssi_floor_dbm, disagree_db: s.proximity_rssi_disagree_db }
}

/// Stable public handle of a merchant: first 6 bytes of HMAC-SHA256(JWT secret, "merchant-handle:" + id), base64url.
pub fn merchant_handle(user_id: &str, s: &Settings) -> String {
    let mut mac = Hmac::<Sha256>::new_from_slice(s.jwt_secret.as_bytes()).expect("HMAC accepts any key length");
    mac.update(format!("merchant-handle:{user_id}").as_bytes());
    b64(&mac.finalize().into_bytes()[..6])
}

#[derive(Debug, Clone, sqlx::FromRow)]
pub struct Intent {
    pub id: String,
    pub payer_id: String,
    pub merchant_id: String,
    pub amount_minor: i64,
    pub currency: String,
    pub status: String,
    pub beacon_hash: Option<String>,
    pub reduced_mode: bool,
    pub payer_rssi: Option<i32>,
    pub merchant_rssi: Option<i32>,
    pub proximity: Option<String>,
    pub expires_at: i64,
    pub claim_expires_at: Option<i64>,
    pub created_at: i64,
    pub updated_at: i64,
    pub completed_at: Option<i64>,
}

const ICOLS: &str = "id, payer_id, merchant_id, amount_minor, currency, status, beacon_hash, reduced_mode, payer_rssi, \
                     merchant_rssi, proximity, expires_at, claim_expires_at, created_at, updated_at, completed_at";

/// JSON shape of `IntentOut` (null fields are omitted).
fn view(i: &Intent, beacon_id: Option<&str>, payer_name: Option<&str>, merchant_name: Option<&str>) -> Value {
    let mut out = Map::new();
    out.insert("intentId".into(), json!(i.id));
    out.insert("status".into(), json!(i.status));
    out.insert("amountMinor".into(), json!(i.amount_minor));
    out.insert("currency".into(), json!(i.currency));
    out.insert("expiresAt".into(), json!(i.expires_at));
    if let Some(v) = beacon_id {
        out.insert("beaconId".into(), json!(v));
    }
    if let Some(v) = payer_name {
        out.insert("payerName".into(), json!(v));
    }
    if let Some(v) = merchant_name {
        out.insert("merchantName".into(), json!(v));
    }
    if let Some(v) = &i.proximity {
        out.insert("proximity".into(), json!(v));
    }
    out.insert("reducedMode".into(), json!(i.reduced_mode));
    Value::Object(out)
}

async fn display_name(conn: &mut PgConnection, user_id: &str) -> Result<Option<String>, sqlx::Error> {
    sqlx::query_scalar::<_, String>("SELECT display_name FROM users WHERE id = $1").bind(user_id).fetch_optional(conn).await
}

async fn load(conn: &mut PgConnection, intent_id: &str, lock: bool) -> Result<Option<Intent>, sqlx::Error> {
    let sql = format!("SELECT {ICOLS} FROM proximity_intents WHERE id = $1{}", if lock { " FOR UPDATE" } else { "" });
    sqlx::query_as::<_, Intent>(&sql).bind(intent_id).fetch_optional(conn).await
}

/// Marks overdue intents EXPIRED (CREATED past `expires_at`, CLAIMED past `claim_expires_at`), optionally only one.
async fn expire_due(pool: &PgPool, intent_id: Option<&str>, t: i64) -> Result<(), sqlx::Error> {
    let mut tx = pool.begin().await?;
    for (column, status) in [("expires_at", "CREATED"), ("claim_expires_at", "CLAIMED")] {
        let sql = format!(
            "UPDATE proximity_intents SET status = 'EXPIRED', beacon_hash = NULL, updated_at = $1 \
             WHERE status = $2 AND {column} < $3 AND ($4::TEXT IS NULL OR id = $4)"
        );
        sqlx::query(&sql).bind(t).bind(status).bind(t).bind(intent_id).execute(&mut *tx).await?;
    }
    tx.commit().await
}

async fn spent_last_day(
    conn: &mut PgConnection,
    payer_id: &str,
    t: i64,
    reduced_only: bool,
    exclude_id: Option<&str>,
) -> Result<i64, sqlx::Error> {
    sqlx::query_scalar::<_, i64>(
        "SELECT COALESCE(SUM(amount_minor), 0)::BIGINT FROM proximity_intents \
         WHERE payer_id = $1 AND created_at >= $2 AND status IN ('COMPLETED', 'CLAIMED') \
         AND ($3::BOOLEAN IS FALSE OR reduced_mode IS TRUE) AND ($4::TEXT IS NULL OR id <> $4)",
    )
    .bind(payer_id)
    .bind(t - DAY)
    .bind(reduced_only)
    .bind(exclude_id)
    .fetch_one(conn)
    .await
}

async fn check_caps(
    conn: &mut PgConnection,
    payer_id: &str,
    amount: i64,
    reduced: bool,
    t: i64,
    s: &Settings,
    exclude_id: Option<&str>,
) -> Result<(), ApiError> {
    let per_payment = if reduced { s.proximity_reduced_max_amount_minor } else { s.proximity_max_amount_minor };
    if amount < 1 || amount > per_payment {
        return Err(ApiError::new(400, if amount > 0 { "AMOUNT_OVER_LIMIT" } else { "INVALID_AMOUNT" }));
    }
    if spent_last_day(&mut *conn, payer_id, t, false, exclude_id).await?.saturating_add(amount) > s.proximity_daily_cap_minor {
        return Err(ApiError::new(409, "DAILY_LIMIT"));
    }
    if reduced && spent_last_day(&mut *conn, payer_id, t, true, exclude_id).await?.saturating_add(amount) > s.proximity_reduced_daily_cap_minor {
        return Err(ApiError::new(409, "DAILY_LIMIT"));
    }
    Ok(())
}

// ---------------------------------------------------------------------------------------------- merchant beacon

/// `POST /beacon` — a fresh one-time nonce for the merchant's QR/BLE beacon.
pub async fn issue_beacon(pool: &PgPool, merchant: &User, s: &Settings) -> Result<Value, ApiError> {
    if merchant.account_type != "PARTNER" {
        return Err(ApiError::new(403, "NOT_ALLOWED"));
    }
    let t = now();
    let handle = merchant_handle(&merchant.id, s);
    let nonce = random_b64(8);
    let ttl = s.proximity_nonce_ttl_seconds;
    let mut tx = pool.begin().await?;
    sqlx::query("DELETE FROM merchant_beacons WHERE merchant_id = $1 AND expires_at < $2")
        .bind(&merchant.id)
        .bind(t - 120)
        .execute(&mut *tx)
        .await?;
    sqlx::query("INSERT INTO merchant_beacons (merchant_id, handle, nonce_hash, issued_at, expires_at) VALUES ($1, $2, $3, $4, $5)")
        .bind(&merchant.id)
        .bind(&handle)
        .bind(hash_token(&nonce))
        .bind(t)
        .bind(t + ttl)
        .execute(&mut *tx)
        .await?;
    tx.commit().await?;
    Ok(json!({"handle": handle, "nonce": nonce, "expiresAt": t + ttl, "ttlSeconds": ttl}))
}

// ---------------------------------------------------------------------------------------------- payer side

/// `POST /intents` — the payer scanned a beacon and asks to pay `amount_minor`.
#[allow(clippy::too_many_arguments)]
pub async fn create_intent(
    pool: &PgPool,
    payer: &User,
    amount_minor: i64,
    currency: &str,
    handle: &str,
    nonce: &str,
    payer_rssi: i64,
    reduced_mode: bool,
    s: &Settings,
) -> Result<Value, ApiError> {
    if payer.account_type != "PERSONAL" {
        return Err(ApiError::new(403, "NOT_ALLOWED"));
    }
    if currency.to_uppercase() != CURRENCY {
        return Err(ApiError::new(400, "UNSUPPORTED_CURRENCY"));
    }
    if !(HANDLE_RE.is_match(handle) && NONCE_RE.is_match(nonce)) {
        return Err(ApiError::new(400, "INVALID_TOKEN"));
    }
    if rules::evaluate(Some(payer_rssi), None, &thresholds(s)) == rules::TOO_FAR {
        return Err(ApiError::new(400, "TOO_FAR"));
    }
    let t = now();
    let beacon_id = random_b64(12);

    let mut tx = pool.begin().await?;
    let merchant_id: Option<String> = sqlx::query_scalar(
        "SELECT merchant_id FROM merchant_beacons WHERE handle = $1 AND nonce_hash = $2 AND expires_at + $3 >= $4 LIMIT 1",
    )
    .bind(handle)
    .bind(hash_token(nonce))
    .bind(s.proximity_nonce_grace_seconds)
    .bind(t)
    .fetch_optional(&mut *tx)
    .await?;
    let merchant = match merchant_id {
        Some(id) => users::get_by_id(&mut tx, &id).await?,
        None => None,
    };
    let Some(merchant) = merchant.filter(|m| m.account_type == "PARTNER" && m.id != payer.id) else {
        return Err(ApiError::new(400, "INVALID_TOKEN"));
    };
    check_caps(&mut tx, &payer.id, amount_minor, reduced_mode, t, s, None).await?;
    let wallet = lock_wallet(&mut tx, &payer.id, &payer.account_type, s).await?;
    if wallet.balance_minor < amount_minor {
        return Err(ApiError::new(409, "INSUFFICIENT_FUNDS"));
    }
    // A payer has at most one open intent: starting a new one cancels the previous.
    sqlx::query(
        "UPDATE proximity_intents SET status = 'CANCELLED', beacon_hash = NULL, updated_at = $1 \
         WHERE payer_id = $2 AND status IN ('CREATED', 'CLAIMED')",
    )
    .bind(t)
    .bind(&payer.id)
    .execute(&mut *tx)
    .await?;
    let intent = Intent {
        id: random_b64(18),
        payer_id: payer.id.clone(),
        merchant_id: merchant.id.clone(),
        amount_minor,
        currency: CURRENCY.to_string(),
        status: "CREATED".into(),
        beacon_hash: Some(hash_token(&beacon_id)),
        reduced_mode,
        payer_rssi: Some(payer_rssi as i32),
        merchant_rssi: None,
        proximity: None,
        expires_at: t + s.proximity_intent_ttl_seconds,
        claim_expires_at: None,
        created_at: t,
        updated_at: t,
        completed_at: None,
    };
    sqlx::query(
        "INSERT INTO proximity_intents (id, payer_id, merchant_id, amount_minor, currency, status, beacon_hash, reduced_mode, \
         payer_rssi, expires_at, created_at, updated_at) VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, $11)",
    )
    .bind(&intent.id)
    .bind(&intent.payer_id)
    .bind(&intent.merchant_id)
    .bind(intent.amount_minor)
    .bind(&intent.currency)
    .bind(&intent.status)
    .bind(&intent.beacon_hash)
    .bind(intent.reduced_mode)
    .bind(intent.payer_rssi)
    .bind(intent.expires_at)
    .bind(t)
    .execute(&mut *tx)
    .await?;
    tx.commit().await?;
    Ok(view(&intent, Some(beacon_id.as_str()), None, Some(merchant.display_name.as_str())))
}

// ---------------------------------------------------------------------------------------------- merchant side

/// `POST /intents/claim` — the merchant confirms it saw the payer, by beacon id (BLE/QR) or, for reduced mode, intent id.
pub async fn claim(
    pool: &PgPool,
    merchant: &User,
    beacon_id: Option<&str>,
    intent_id: Option<&str>,
    merchant_rssi: Option<i64>,
    s: &Settings,
) -> Result<Value, ApiError> {
    if merchant.account_type != "PARTNER" {
        return Err(ApiError::new(403, "NOT_ALLOWED"));
    }
    let t = now();
    expire_due(pool, None, t).await?;
    let th = thresholds(s);
    let beacon_id = beacon_id.filter(|b| !b.is_empty());
    let intent_id = intent_id.filter(|i| !i.is_empty());

    let mut conn = pool.acquire().await?;
    let (intent, reading) = if let Some(beacon) = beacon_id {
        if !BEACON_RE.is_match(beacon) {
            return Err(ApiError::new(400, "INVALID_TOKEN"));
        }
        let found = sqlx::query_as::<_, Intent>(&format!("SELECT {ICOLS} FROM proximity_intents WHERE beacon_hash = $1 LIMIT 1"))
            .bind(hash_token(beacon))
            .fetch_optional(&mut *conn)
            .await?;
        (found, merchant_rssi)
    } else if let Some(id) = intent_id {
        // Without a beacon the merchant may only claim reduced-mode intents (no merchant signal reading).
        (load(&mut conn, id, false).await?.filter(|i| i.reduced_mode), None)
    } else {
        return Err(ApiError::new(400, "INVALID_TOKEN"));
    };

    let Some(intent) = intent.filter(|i| i.merchant_id == merchant.id) else {
        return Err(ApiError::new(400, "INVALID_TOKEN"));
    };
    if intent.status != "CREATED" {
        return Err(ApiError::new(409, "SESSION_NOT_OPEN"));
    }
    if beacon_id.is_some() && !rules::valid_rssi(reading) {
        return Err(ApiError::new(400, "TOO_FAR"));
    }
    let verdict = rules::evaluate(intent.payer_rssi.map(i64::from), reading, &th);
    if verdict == rules::TOO_FAR {
        return Err(ApiError::new(400, "TOO_FAR"));
    }

    // Conditional update: only one concurrent claim can win.
    let won = sqlx::query(
        "UPDATE proximity_intents SET status = 'CLAIMED', beacon_hash = NULL, merchant_rssi = $1, proximity = $2, \
         claim_expires_at = $3, updated_at = $4 \
         WHERE id = $5 AND status = 'CREATED' AND merchant_id = $6 AND expires_at >= $7",
    )
    .bind(reading.map(|r| r as i32))
    .bind(verdict)
    .bind(t + s.proximity_claim_ttl_seconds)
    .bind(t)
    .bind(&intent.id)
    .bind(&merchant.id)
    .bind(t)
    .execute(&mut *conn)
    .await?
    .rows_affected();
    let fresh = load(&mut conn, &intent.id, false).await?;
    let Some(fresh) = fresh.filter(|_| won == 1) else { return Err(ApiError::new(409, "SESSION_NOT_OPEN")) };
    let payer_name = display_name(&mut conn, &fresh.payer_id).await?;
    Ok(view(&fresh, None, payer_name.as_deref(), None))
}

/// `GET /inbox` — the merchant's pending reduced-mode requests (newest first, at most 5).
pub async fn inbox(pool: &PgPool, merchant: &User) -> Result<Vec<Value>, ApiError> {
    if merchant.account_type != "PARTNER" {
        return Err(ApiError::new(403, "NOT_ALLOWED"));
    }
    expire_due(pool, None, now()).await?;
    let mut conn = pool.acquire().await?;
    let rows = sqlx::query_as::<_, Intent>(&format!(
        "SELECT {ICOLS} FROM proximity_intents WHERE merchant_id = $1 AND status = 'CREATED' AND reduced_mode IS TRUE \
         ORDER BY created_at DESC LIMIT 5"
    ))
    .bind(&merchant.id)
    .fetch_all(&mut *conn)
    .await?;
    let mut out = Vec::with_capacity(rows.len());
    for r in &rows {
        let payer_name = display_name(&mut conn, &r.payer_id).await?;
        out.push(view(r, None, payer_name.as_deref(), None));
    }
    Ok(out)
}

/// `POST /intents/{id}/accept` — the merchant accepts a claimed intent; the money moves.
pub async fn accept(pool: &PgPool, merchant: &User, intent_id: &str, s: &Settings) -> Result<Value, ApiError> {
    let t = now();
    expire_due(pool, Some(intent_id), t).await?;
    let mut tx = pool.begin().await?;
    let Some(mut intent) = load(&mut tx, intent_id, true).await?.filter(|i| i.merchant_id == merchant.id) else {
        return Err(ApiError::new(404, "NOT_FOUND"));
    };
    if intent.status == "COMPLETED" {
        return Ok(view(&intent, None, None, None));
    }
    if intent.status != "CLAIMED" {
        return Err(ApiError::new(409, "SESSION_NOT_OPEN"));
    }
    let Some(payer) = users::get_by_id(&mut tx, &intent.payer_id).await? else { return Err(ApiError::internal()) };
    check_caps(&mut tx, &payer.id, intent.amount_minor, intent.reduced_mode, t, s, Some(intent.id.as_str())).await?;
    settle_transfer(&mut tx, &payer, merchant, intent.amount_minor, &intent.id, t, s).await?;
    sqlx::query("UPDATE proximity_intents SET status = 'COMPLETED', completed_at = $1, updated_at = $1, beacon_hash = NULL WHERE id = $2")
        .bind(t)
        .bind(&intent.id)
        .execute(&mut *tx)
        .await?;
    tx.commit().await?;
    intent.status = "COMPLETED".into();
    intent.completed_at = Some(t);
    intent.updated_at = t;
    intent.beacon_hash = None;
    Ok(view(&intent, None, None, None))
}

/// `POST /intents/{id}/cancel` and `/decline`. The payer can cancel while CREATED or CLAIMED; the merchant only
/// once it is CLAIMED (declining). Otherwise the intent is returned unchanged.
pub async fn cancel(pool: &PgPool, user: &User, intent_id: &str) -> Result<Value, ApiError> {
    let t = now();
    expire_due(pool, Some(intent_id), t).await?;
    let mut tx = pool.begin().await?;
    let Some(mut intent) = load(&mut tx, intent_id, true).await?.filter(|i| user.id == i.payer_id || user.id == i.merchant_id) else {
        return Err(ApiError::new(404, "NOT_FOUND"));
    };
    if intent.status == "COMPLETED" {
        return Err(ApiError::new(409, "ALREADY_COMPLETED"));
    }
    if is_open(&intent.status) && (user.id == intent.payer_id || intent.status == "CLAIMED") {
        sqlx::query("UPDATE proximity_intents SET status = 'CANCELLED', beacon_hash = NULL, updated_at = $1 WHERE id = $2")
            .bind(t)
            .bind(&intent.id)
            .execute(&mut *tx)
            .await?;
        intent.status = "CANCELLED".into();
        intent.beacon_hash = None;
        intent.updated_at = t;
    }
    tx.commit().await?;
    Ok(view(&intent, None, None, None))
}

/// `GET /intents/{id}` — status polling for either participant.
pub async fn get_intent(pool: &PgPool, user: &User, intent_id: &str) -> Result<Value, ApiError> {
    expire_due(pool, Some(intent_id), now()).await?;
    let mut conn = pool.acquire().await?;
    let Some(intent) = load(&mut conn, intent_id, false).await?.filter(|i| user.id == i.payer_id || user.id == i.merchant_id) else {
        return Err(ApiError::new(404, "NOT_FOUND"));
    };
    let (mut payer_name, mut merchant_name) = (None, None);
    if user.id == intent.merchant_id {
        payer_name = display_name(&mut conn, &intent.payer_id).await?;
    } else {
        merchant_name = display_name(&mut conn, &intent.merchant_id).await?;
    }
    Ok(view(&intent, None, payer_name.as_deref(), merchant_name.as_deref()))
}

/// Housekeeping: expire what is due, drop finished intents older than 30 days and long-expired beacons.
pub async fn purge_old(pool: &PgPool, t: i64) -> Result<(), sqlx::Error> {
    expire_due(pool, None, t).await?;
    sqlx::query("DELETE FROM proximity_intents WHERE status NOT IN ('CREATED', 'CLAIMED') AND updated_at < $1")
        .bind(t - 30 * DAY)
        .execute(pool)
        .await?;
    sqlx::query("DELETE FROM merchant_beacons WHERE expires_at < $1").bind(t - 3600).execute(pool).await?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn handle_is_stable_8_chars_and_per_user() {
        let s = Settings::for_tests();
        let a = merchant_handle("user-a", &s);
        assert_eq!(a.len(), 8);
        assert_eq!(a, merchant_handle("user-a", &s));
        assert_ne!(a, merchant_handle("user-b", &s));
        assert!(HANDLE_RE.is_match(&a));
    }

    #[test]
    fn token_shapes() {
        assert_eq!(random_b64(8).len(), 11);
        assert_eq!(random_b64(12).len(), 16);
        assert_eq!(random_b64(18).len(), 24);
        assert!(NONCE_RE.is_match(&random_b64(8)));
        assert!(BEACON_RE.is_match(&random_b64(12)));
        assert!(!HANDLE_RE.is_match("short"));
    }

    #[test]
    fn open_statuses() {
        assert!(is_open("CREATED") && is_open("CLAIMED"));
        assert!(!is_open("COMPLETED") && !is_open("EXPIRED") && !is_open("CANCELLED"));
    }

    #[test]
    fn view_omits_empty_fields() {
        let i = Intent {
            id: "i".into(),
            payer_id: "p".into(),
            merchant_id: "m".into(),
            amount_minor: 500,
            currency: "PHP".into(),
            status: "CREATED".into(),
            beacon_hash: None,
            reduced_mode: false,
            payer_rssi: Some(-50),
            merchant_rssi: None,
            proximity: None,
            expires_at: 99,
            claim_expires_at: None,
            created_at: 1,
            updated_at: 1,
            completed_at: None,
        };
        let v = view(&i, Some("b"), None, Some("Shop"));
        assert_eq!(v["beaconId"], "b");
        assert_eq!(v["merchantName"], "Shop");
        assert!(v.get("payerName").is_none() && v.get("proximity").is_none());
        assert_eq!(v["reducedMode"], false);
    }
}
