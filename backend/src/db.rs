use std::time::{SystemTime, UNIX_EPOCH};

use sqlx::PgPool;

pub fn now() -> i64 {
    SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_secs() as i64).unwrap_or(0)
}

/// Applies the SQL files in `migrations/` that have not run yet (tracked in the `_sqlx_migrations` table).
/// sqlx takes its own advisory lock, so several instances can start against one database safely. The baseline file
/// is idempotent, so a database created before migrations existed is adopted as is.
/// To change the schema add `migrations/NNNN_name.sql`; never edit a file that has been applied.
pub async fn init(pool: &PgPool) -> Result<(), sqlx::Error> {
    sqlx::migrate!("./migrations").run(pool).await?;
    Ok(())
}

/// Housekeeping: old sync tombstones, expired auth rows, and stale proximity intents/beacons.
pub async fn maintenance(pool: &PgPool, tombstone_retention_days: i64) -> Result<(), sqlx::Error> {
    let t = now();
    let purged = crate::sync::purge_tombstones(pool, tombstone_retention_days).await?;
    if purged > 0 {
        tracing::info!("purged {purged} old tombstones");
    }
    sqlx::query("DELETE FROM refresh_tokens WHERE expires_at < $1 OR (revoked_at IS NOT NULL AND revoked_at < $2)")
        .bind(t)
        .bind(t - 7 * 86400)
        .execute(pool)
        .await?;
    sqlx::query("DELETE FROM phone_codes WHERE expires_at < $1").bind(t).execute(pool).await?;
    sqlx::query("DELETE FROM phone_proofs WHERE expires_at < $1").bind(t).execute(pool).await?;
    crate::proximity::purge_old(pool, t).await?;
    Ok(())
}
