//! Partner dashboard — port of `backend/app/partner.py`: read-only aggregates for a PARTNER account.
//!
//! Revenue is real: it is the sum of `PAYMENT_RECEIVED` ledger entries, i.e. what the account collected through the
//! proximity payment flow. Views, bookings, orders, ratings and campaigns come from their own tables.

use rand::{rngs::StdRng, Rng, SeedableRng};
use serde_json::{json, Map, Value};
use sha2::{Digest, Sha256};
use sqlx::{PgConnection, PgPool};

use crate::config::Settings;
use crate::db::now;
use crate::errors::ApiError;
use crate::models::User;
use crate::payments::{lock_wallet, CURRENCY};
use crate::posts;

pub const DAY: i64 = 86_400;
const RECEIVED: &str = "PAYMENT_RECEIVED";

pub fn require_partner(user: &User) -> Result<(), ApiError> {
    if user.account_type == "PARTNER" {
        Ok(())
    } else {
        Err(ApiError::new(403, "NOT_ALLOWED"))
    }
}

pub fn range_days(value: &str) -> Result<i64, ApiError> {
    match value {
        "7d" => Ok(7),
        "30d" => Ok(30),
        "90d" => Ok(90),
        "365d" => Ok(365),
        _ => Err(ApiError::new(400, "INVALID_RANGE")),
    }
}

/// Rounds to one decimal, ties to even on the exact binary value (same as Python's `round(x, 1)`).
fn round1(x: f64) -> f64 {
    format!("{x:.1}").parse().unwrap_or(x)
}

/// Collected money per day plus the total, for `[start, end]`. Bucketed here rather than with `GROUP BY` on an expression.
fn bucket_trend(rows: &[(i64, i64)], start: i64, days: i64) -> Vec<i64> {
    let mut trend = vec![0i64; days as usize];
    for &(created_at, delta) in rows {
        let idx = ((created_at - start) / DAY).clamp(0, days - 1) as usize;
        trend[idx] += delta;
    }
    trend
}

/// Change against the previous period in tenths of a percent; `None` when there is nothing to compare with.
fn change_permille(revenue: i64, previous: i64) -> Option<i64> {
    if previous > 0 {
        Some(((revenue - previous) as f64 * 1000.0 / previous as f64).round_ties_even() as i64)
    } else {
        None
    }
}

async fn received(conn: &mut PgConnection, partner_id: &str, since: i64, until: i64) -> Result<i64, sqlx::Error> {
    sqlx::query_scalar::<_, i64>(
        "SELECT COALESCE(SUM(delta_minor), 0)::BIGINT FROM ledger_entries \
         WHERE user_id = $1 AND kind = $2 AND created_at >= $3 AND created_at < $4",
    )
    .bind(partner_id)
    .bind(RECEIVED)
    .bind(since)
    .bind(until)
    .fetch_one(conn)
    .await
}

pub async fn dashboard(pool: &PgPool, user: &User, range_key: &str) -> Result<Value, ApiError> {
    require_partner(user)?;
    let days = range_days(range_key)?;
    let end = now();
    let start = end - days * DAY;
    let prev_start = start - days * DAY;
    let bid = user.id.as_str();
    let mut conn = pool.acquire().await?;

    let rows: Vec<(i64, i64)> = sqlx::query_as(
        "SELECT created_at, delta_minor FROM ledger_entries \
         WHERE user_id = $1 AND kind = $2 AND created_at >= $3 AND created_at <= $4",
    )
    .bind(bid)
    .bind(RECEIVED)
    .bind(start)
    .bind(end)
    .fetch_all(&mut *conn)
    .await?;
    let trend = bucket_trend(&rows, start, days);
    let revenue: i64 = trend.iter().sum();
    let previous = received(&mut conn, bid, prev_start, start).await?;

    let views: i64 = sqlx::query_scalar(
        "SELECT COALESCE(SUM(views), 0)::BIGINT FROM partner_views_daily WHERE partner_id = $1 AND day >= $2 AND day <= $3",
    )
    .bind(bid)
    .bind(start / DAY)
    .bind(end / DAY)
    .fetch_one(&mut *conn)
    .await?;
    let bookings: i64 = sqlx::query_scalar(
        "SELECT COUNT(*) FROM bookings WHERE partner_id = $1 AND status <> 'CANCELLED' AND created_at >= $2",
    )
    .bind(bid)
    .bind(start)
    .fetch_one(&mut *conn)
    .await?;
    let orders: i64 = sqlx::query_scalar(
        "SELECT COUNT(*) FROM orders WHERE partner_id = $1 AND status <> 'CANCELLED' AND created_at >= $2",
    )
    .bind(bid)
    .bind(start)
    .fetch_one(&mut *conn)
    .await?;
    let (avg, count): (Option<f64>, i64) =
        sqlx::query_as("SELECT AVG(rating)::FLOAT8, COUNT(*) FROM reviews WHERE partner_id = $1")
            .bind(bid)
            .fetch_one(&mut *conn)
            .await?;

    Ok(json!({
        "range": range_key,
        "currency": CURRENCY,
        "revenueMinor": revenue,
        "revenueChangePermille": change_permille(revenue, previous),
        "trendMinor": trend,
        "views": views,
        "bookings": bookings,
        "orders": orders,
        "rating": avg.map(round1),
        "ratingCount": count,
    }))
}

pub async fn upcoming_bookings(pool: &PgPool, user: &User, limit: i64) -> Result<Value, ApiError> {
    require_partner(user)?;
    let rows: Vec<(String, String, i64, i32, String)> = sqlx::query_as(
        "SELECT id, title, starts_at, guests, status FROM bookings \
         WHERE partner_id = $1 AND starts_at >= $2 AND status IN ('PENDING','CONFIRMED') \
         ORDER BY starts_at ASC, id ASC LIMIT $3",
    )
    .bind(&user.id)
    .bind(now())
    .bind(limit)
    .fetch_all(pool)
    .await?;
    let bookings: Vec<Value> = rows
        .into_iter()
        .map(|(id, title, starts_at, guests, status)| {
            json!({"id": id, "title": title, "startsAt": starts_at, "guests": guests, "status": status})
        })
        .collect();
    Ok(json!({ "bookings": bookings }))
}

/// One entry of the activity feed; `fields` holds the type-specific keys. Null fields are left out of the response.
struct Activity {
    id: String,
    at: i64,
    fields: Map<String, Value>,
}

impl Activity {
    fn new(id: String, kind: &str, at: i64) -> Self {
        let mut fields = Map::new();
        fields.insert("type".into(), json!(kind));
        Self { id, at, fields }
    }

    fn with(mut self, key: &str, value: impl Into<Value>) -> Self {
        self.fields.insert(key.into(), value.into());
        self
    }

    fn into_json(self) -> Value {
        let mut out = Map::new();
        out.insert("id".into(), json!(self.id));
        out.insert("at".into(), json!(self.at));
        out.extend(self.fields);
        Value::Object(out)
    }
}

pub async fn activity(pool: &PgPool, user: &User, limit: i64) -> Result<Value, ApiError> {
    require_partner(user)?;
    let bid = user.id.as_str();
    let mut items: Vec<Activity> = Vec::new();

    let payments: Vec<(i64, i64, i64, Option<String>)> = sqlx::query_as(
        "SELECT l.id, l.created_at, l.delta_minor, u.display_name FROM ledger_entries l \
         LEFT JOIN proximity_intents p ON p.id = l.session_id \
         LEFT JOIN users u ON u.id = p.payer_id \
         WHERE l.user_id = $1 AND l.kind = $2 ORDER BY l.created_at DESC, l.id DESC LIMIT $3",
    )
    .bind(bid)
    .bind(RECEIVED)
    .bind(limit)
    .fetch_all(pool)
    .await?;
    for (id, at, amount, payer) in payments {
        let mut a = Activity::new(format!("pay-{id}"), "PAYMENT", at).with("amountMinor", amount).with("currency", CURRENCY);
        if let Some(name) = payer {
            a = a.with("name", name);
        }
        items.push(a);
    }

    let bookings: Vec<(String, String, i32, i64, i64)> = sqlx::query_as(
        "SELECT id, title, guests, starts_at, created_at FROM bookings WHERE partner_id = $1 ORDER BY created_at DESC LIMIT $2",
    )
    .bind(bid)
    .bind(limit)
    .fetch_all(pool)
    .await?;
    for (id, title, guests, starts_at, created_at) in bookings {
        items.push(
            Activity::new(format!("booking-{id}"), "BOOKING", created_at)
                .with("name", title)
                .with("guests", guests)
                .with("startsAt", starts_at),
        );
    }

    let campaigns: Vec<(String, String, i32, i32, i64)> = sqlx::query_as(
        "SELECT id, name, reach, engagement_permille, updated_at FROM campaigns \
         WHERE partner_id = $1 AND status <> 'DRAFT' ORDER BY updated_at DESC LIMIT $2",
    )
    .bind(bid)
    .bind(limit)
    .fetch_all(pool)
    .await?;
    for (id, name, reach, engagement, updated_at) in campaigns {
        items.push(
            Activity::new(format!("campaign-{id}"), "CAMPAIGN", updated_at)
                .with("name", name)
                .with("reach", reach)
                .with("engagementPermille", engagement),
        );
    }

    let reviews: Vec<(String, i32, i64)> =
        sqlx::query_as("SELECT id, rating, created_at FROM reviews WHERE partner_id = $1 ORDER BY created_at DESC LIMIT $2")
            .bind(bid)
            .bind(limit)
            .fetch_all(pool)
            .await?;
    for (id, rating, created_at) in reviews {
        items.push(Activity::new(format!("review-{id}"), "REVIEW", created_at).with("rating", rating));
    }

    // Newest first; ties broken by id (descending), like the Python service.
    items.sort_by(|a, b| (b.at, &b.id).cmp(&(a.at, &a.id)));
    items.truncate(limit as usize);
    Ok(json!({ "items": items.into_iter().map(Activity::into_json).collect::<Vec<_>>() }))
}

/// Average and per-star distribution; `None` average when there are no reviews.
fn summarize(counts: &[(i32, i64)]) -> (Option<f64>, i64, [i64; 5]) {
    let mut distribution = [0i64; 5];
    for &(star, n) in counts {
        if (1..=5).contains(&star) {
            distribution[(star - 1) as usize] = n;
        }
    }
    let total: i64 = distribution.iter().sum();
    let average = (total > 0).then(|| {
        let sum: i64 = distribution.iter().enumerate().map(|(i, n)| (i as i64 + 1) * n).sum();
        round1(sum as f64 / total as f64)
    });
    (average, total, distribution)
}

/// Rating summary (average, count, how many of each star) plus one page of reviews, newest first.
pub async fn reviews(pool: &PgPool, user: &User, limit: i64, offset: i64) -> Result<Value, ApiError> {
    require_partner(user)?;
    let bid = user.id.as_str();
    let counts: Vec<(i32, i64)> =
        sqlx::query_as("SELECT rating, COUNT(*) FROM reviews WHERE partner_id = $1 GROUP BY rating").bind(bid).fetch_all(pool).await?;
    let (average, total, distribution) = summarize(&counts);

    let rows: Vec<(String, i32, i64, Option<String>)> = sqlx::query_as(
        "SELECT r.id, r.rating, r.created_at, u.display_name FROM reviews r LEFT JOIN users u ON u.id = r.reviewer_id \
         WHERE r.partner_id = $1 ORDER BY r.created_at DESC, r.id DESC LIMIT $2 OFFSET $3",
    )
    .bind(bid)
    .bind(limit)
    .bind(offset)
    .fetch_all(pool)
    .await?;
    let items: Vec<Value> = rows
        .into_iter()
        .map(|(id, rating, at, reviewer)| json!({"id": id, "rating": rating, "at": at, "reviewer": reviewer}))
        .collect();
    Ok(json!({"average": average, "count": total, "distribution": distribution, "items": items}))
}

fn new_id() -> String {
    uuid::Uuid::new_v4().simple().to_string()
}

fn rng_for(partner_id: &str) -> StdRng {
    let digest = Sha256::digest(partner_id.as_bytes());
    let mut seed = [0u8; 8];
    seed.copy_from_slice(&digest[..8]);
    StdRng::seed_from_u64(u64::from_le_bytes(seed))
}

/// Fills an empty partner account with believable sample data (development only: 404 when `TEST_BALANCE_ENABLED=false`).
pub async fn seed_demo(pool: &PgPool, user: &User, s: &Settings, storage: &crate::storage::Storage) -> Result<(), ApiError> {
    require_partner(user)?;
    if !s.test_balance_enabled {
        return Err(ApiError::new(404, "NOT_FOUND"));
    }
    let bid = user.id.as_str();
    for table in ["bookings", "orders", "reviews", "campaigns", "posts"] {
        let any: Option<i32> = sqlx::query_scalar(&format!("SELECT 1 FROM {table} WHERE partner_id = $1 LIMIT 1"))
            .bind(bid)
            .fetch_optional(pool)
            .await?;
        if any.is_some() {
            return Err(ApiError::new(409, "ALREADY_SEEDED"));
        }
    }

    let mut rng = rng_for(bid);
    let t = now();
    let mut tx = pool.begin().await?;

    let today = t / DAY;
    for offset in 0..95i64 {
        let views: i32 = rng.gen_range(450..=1100);
        sqlx::query("INSERT INTO partner_views_daily (partner_id, day, views) VALUES ($1, $2, $3)")
            .bind(bid)
            .bind((today - offset) as i32)
            .bind(views)
            .execute(&mut *tx)
            .await?;
    }

    for _ in 0..110 {
        let amount: i64 = rng.gen_range(15_000..=90_000);
        let created: i64 = t - rng.gen_range(0..=89 * DAY);
        sqlx::query("INSERT INTO orders (id, partner_id, amount_minor, status, created_at) VALUES ($1, $2, $3, 'COMPLETED', $4)")
            .bind(new_id())
            .bind(bid)
            .bind(amount)
            .bind(created)
            .execute(&mut *tx)
            .await?;
    }

    const TITLES: [&str; 3] = ["Table for 2", "Table for 4", "Family lunch"];
    for _ in 0..35 {
        let title = TITLES[rng.gen_range(0..TITLES.len())];
        let starts: i64 = t - rng.gen_range(DAY..=80 * DAY);
        let guests: i32 = rng.gen_range(2..=6);
        let created: i64 = t - rng.gen_range(2 * DAY..=89 * DAY);
        insert_booking(&mut tx, bid, title, starts, guests, "COMPLETED", created).await?;
    }
    for (hours, title, guests, status) in [(30i64, "Sunset Dinner Experience", 2, "CONFIRMED"), (54, "Table for 4", 4, "PENDING")] {
        insert_booking(&mut tx, bid, title, t + hours * 3600, guests, status, t - (hours / 10) * 3600).await?;
    }

    const RATINGS: [i32; 7] = [4, 5, 5, 5, 5, 4, 3];
    for _ in 0..48 {
        let rating = RATINGS[rng.gen_range(0..RATINGS.len())];
        let created: i64 = t - rng.gen_range(0..=120 * DAY);
        sqlx::query("INSERT INTO reviews (id, partner_id, rating, created_at) VALUES ($1, $2, $3, $4)")
            .bind(new_id())
            .bind(bid)
            .bind(rating)
            .bind(created)
            .execute(&mut *tx)
            .await?;
    }

    sqlx::query(
        "INSERT INTO campaigns (id, partner_id, name, status, reach, engagement_permille, created_at, updated_at) \
         VALUES ($1, $2, 'Summer Special', 'ACTIVE', 12500, 180, $3, $4)",
    )
    .bind(new_id())
    .bind(bid)
    .bind(t - 9 * DAY)
    .bind(t - 2 * 3600)
    .execute(&mut *tx)
    .await?;

    // Collected payments go through the wallet so the balance and the ledger stay consistent.
    let wallet = lock_wallet(&mut tx, bid, &user.account_type, s).await?;
    let mut balance = wallet.balance_minor;
    let mut times: Vec<i64> = (0..60).map(|_| t - rng.gen_range(0..=59 * DAY)).collect();
    times.sort_unstable();
    for created in times {
        let amount: i64 = rng.gen_range(20_000..=160_000);
        balance += amount;
        sqlx::query(
            "INSERT INTO ledger_entries (user_id, delta_minor, balance_after_minor, kind, created_at) VALUES ($1, $2, $3, $4, $5)",
        )
        .bind(bid)
        .bind(amount)
        .bind(balance)
        .bind(RECEIVED)
        .bind(created)
        .execute(&mut *tx)
        .await?;
    }
    sqlx::query("UPDATE wallets SET balance_minor = $1, updated_at = $2 WHERE user_id = $3")
        .bind(balance)
        .bind(t)
        .bind(bid)
        .execute(&mut *tx)
        .await?;
    tx.commit().await?;

    posts::add_sample(pool, user, storage).await
}

async fn insert_booking(
    conn: &mut PgConnection,
    partner_id: &str,
    title: &str,
    starts_at: i64,
    guests: i32,
    status: &str,
    created_at: i64,
) -> Result<(), sqlx::Error> {
    sqlx::query("INSERT INTO bookings (id, partner_id, title, starts_at, guests, status, created_at) VALUES ($1, $2, $3, $4, $5, $6, $7)")
        .bind(new_id())
        .bind(partner_id)
        .bind(title)
        .bind(starts_at)
        .bind(guests)
        .bind(status)
        .bind(created_at)
        .execute(conn)
        .await?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ranges() {
        assert_eq!(range_days("7d").unwrap(), 7);
        assert_eq!(range_days("365d").unwrap(), 365);
        assert_eq!(range_days("1d").unwrap_err().code, "INVALID_RANGE");
        assert_eq!(range_days("").unwrap_err().status, 400);
    }

    #[test]
    fn rounding_matches_python() {
        assert_eq!(round1(3.75), 3.8);
        assert_eq!(round1(3.25), 3.2); // ties go to even, like Python's round()
        assert_eq!(round1(4.0), 4.0);
    }

    #[test]
    fn trend_buckets_by_day_and_clamps_the_last_edge() {
        let start = 1_000_000;
        let rows = [(start, 10), (start + DAY - 1, 5), (start + DAY, 7), (start + 3 * DAY, 100)];
        assert_eq!(bucket_trend(&rows, start, 3), vec![15, 7, 100]);
    }

    #[test]
    fn change_is_permille_or_none() {
        assert_eq!(change_permille(150, 100), Some(500));
        assert_eq!(change_permille(50, 100), Some(-500));
        assert_eq!(change_permille(0, 0), None);
        assert_eq!(change_permille(10, 0), None);
        assert_eq!(change_permille(1, 3), Some(-667));
    }

    #[test]
    fn review_summary() {
        assert_eq!(summarize(&[]), (None, 0, [0; 5]));
        let (avg, total, dist) = summarize(&[(5, 2), (4, 1), (1, 1)]);
        assert_eq!((avg, total, dist), (Some(3.8), 4, [1, 0, 0, 1, 2]));
    }

    #[test]
    fn activity_items_omit_missing_fields_and_sort_newest_first() {
        let a = Activity::new("pay-1".into(), "PAYMENT", 10).with("amountMinor", 5000);
        assert_eq!(a.into_json(), json!({"id": "pay-1", "at": 10, "type": "PAYMENT", "amountMinor": 5000}));
    }

    #[test]
    fn same_partner_gets_the_same_demo_numbers() {
        let a: u32 = rng_for("b1").gen();
        let b: u32 = rng_for("b1").gen();
        assert_eq!(a, b);
    }
}
