//! Wallet and ledger — port of `backend/app/payments.py`.

use sqlx::PgConnection;

use crate::config::Settings;
use crate::db::now;
use crate::errors::ApiError;
use crate::models::User;

pub const CURRENCY: &str = "PHP";
pub const MAX_TEST_BALANCE_MINOR: i64 = 100_000_000_000;

#[derive(Debug, Clone, sqlx::FromRow)]
pub struct Wallet {
    pub user_id: String,
    pub currency: String,
    pub balance_minor: i64,
    pub updated_at: i64,
}

fn starting_balance(user_type: &str, s: &Settings) -> i64 {
    if user_type == "PERSONAL" {
        s.test_starting_balance_minor
    } else {
        0
    }
}

/// Creates the wallet on first use, then returns it row-locked (`FOR UPDATE`) for the rest of the transaction.
pub async fn lock_wallet(conn: &mut PgConnection, user_id: &str, user_type: &str, s: &Settings) -> Result<Wallet, sqlx::Error> {
    sqlx::query(
        "INSERT INTO wallets (user_id, currency, balance_minor, updated_at) VALUES ($1, $2, $3, $4) \
         ON CONFLICT (user_id) DO NOTHING",
    )
    .bind(user_id)
    .bind(CURRENCY)
    .bind(starting_balance(user_type, s))
    .bind(now())
    .execute(&mut *conn)
    .await?;
    sqlx::query_as::<_, Wallet>(
        "SELECT user_id, currency, balance_minor, updated_at FROM wallets WHERE user_id = $1 FOR UPDATE",
    )
    .bind(user_id)
    .fetch_one(conn)
    .await
}

pub async fn get_wallet(pool: &sqlx::PgPool, user: &User, s: &Settings) -> Result<Wallet, ApiError> {
    let mut tx = pool.begin().await?;
    let w = lock_wallet(&mut tx, &user.id, &user.account_type, s).await?;
    tx.commit().await?;
    Ok(w)
}

/// Dev/test helper: sets the balance and records a `TEST_SET` ledger entry. 404 when disabled (production).
pub async fn set_test_balance(pool: &sqlx::PgPool, user: &User, minor: i64, s: &Settings) -> Result<Wallet, ApiError> {
    if !s.test_balance_enabled {
        return Err(ApiError::new(404, "NOT_FOUND"));
    }
    if !(0..=MAX_TEST_BALANCE_MINOR).contains(&minor) {
        return Err(ApiError::new(400, "INVALID_AMOUNT"));
    }
    let mut tx = pool.begin().await?;
    let mut wallet = lock_wallet(&mut tx, &user.id, &user.account_type, s).await?;
    let t = now();
    sqlx::query(
        "INSERT INTO ledger_entries (user_id, delta_minor, balance_after_minor, kind, created_at) VALUES ($1, $2, $3, 'TEST_SET', $4)",
    )
    .bind(&user.id)
    .bind(minor - wallet.balance_minor)
    .bind(minor)
    .bind(t)
    .execute(&mut *tx)
    .await?;
    sqlx::query("UPDATE wallets SET balance_minor = $1, updated_at = $2 WHERE user_id = $3")
        .bind(minor)
        .bind(t)
        .bind(&user.id)
        .execute(&mut *tx)
        .await?;
    tx.commit().await?;
    wallet.balance_minor = minor;
    wallet.updated_at = t;
    Ok(wallet)
}

/// Moves `amount_minor` from payer to receiver and writes both ledger entries. Wallets are locked in id order,
/// so two opposite transfers cannot deadlock. 409 `INSUFFICIENT_FUNDS` when the payer cannot cover it.
pub async fn settle_transfer(
    conn: &mut PgConnection,
    payer: &User,
    receiver: &User,
    amount_minor: i64,
    ref_id: &str,
    t: i64,
    s: &Settings,
) -> Result<(), ApiError> {
    let mut pairs = vec![(payer.id.as_str(), payer.account_type.as_str()), (receiver.id.as_str(), receiver.account_type.as_str())];
    pairs.sort_unstable();
    pairs.dedup();
    let mut src: Option<Wallet> = None;
    let mut dst: Option<Wallet> = None;
    for (uid, utype) in pairs {
        let w = lock_wallet(&mut *conn, uid, utype, s).await?;
        if uid == payer.id {
            src = Some(w.clone());
        }
        if uid == receiver.id {
            dst = Some(w);
        }
    }
    let (Some(src), Some(dst)) = (src, dst) else { return Err(ApiError::internal()) };
    if src.balance_minor < amount_minor {
        return Err(ApiError::new(409, "INSUFFICIENT_FUNDS"));
    }
    let src_after = src.balance_minor - amount_minor;
    // A transfer to oneself is a no-op for the balance (never created by the proximity flow).
    let dst_after = if src.user_id == dst.user_id { src_after + amount_minor } else { dst.balance_minor + amount_minor };
    for (uid, balance) in [(&src.user_id, src_after), (&dst.user_id, dst_after)] {
        sqlx::query("UPDATE wallets SET balance_minor = $1, updated_at = $2 WHERE user_id = $3")
            .bind(balance)
            .bind(t)
            .bind(uid)
            .execute(&mut *conn)
            .await?;
    }
    for (uid, delta, after, kind) in [
        (&src.user_id, -amount_minor, src_after, "PAYMENT_SENT"),
        (&dst.user_id, amount_minor, dst_after, "PAYMENT_RECEIVED"),
    ] {
        sqlx::query(
            "INSERT INTO ledger_entries (session_id, user_id, delta_minor, balance_after_minor, kind, created_at) \
             VALUES ($1, $2, $3, $4, $5, $6)",
        )
        .bind(ref_id)
        .bind(uid)
        .bind(delta)
        .bind(after)
        .bind(kind)
        .bind(t)
        .execute(&mut *conn)
        .await?;
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn starting_balance_only_for_personal_accounts() {
        let mut s = Settings::for_tests();
        s.test_starting_balance_minor = 10_000;
        assert_eq!(starting_balance("PERSONAL", &s), 10_000);
        assert_eq!(starting_balance("PARTNER", &s), 0);
    }
}
