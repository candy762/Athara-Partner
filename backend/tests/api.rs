//! End-to-end API tests against a real PostgreSQL database. See tests/common/mod.rs for the setup
//! (`DATABASE_URL_TEST=postgresql://app:***@127.0.0.1:5432/app_test cargo test`).

mod common;

use common::*;
use serde_json::json;

macro_rules! app {
    () => {
        match spawn().await {
            Some(a) => a,
            None => return,
        }
    };
}

async fn push(app: &TestApp, token: &str, mutation: serde_json::Value) -> (u16, serde_json::Value) {
    app.post("/v1/sync/teams/push", Some(token), json!({"mutations": [mutation]})).await
}

#[tokio::test]
async fn health_and_unknown_routes() {
    let app = app!();
    let (status, v) = app.get("/health", None).await;
    assert_eq!((status, v["status"].as_str()), (200, Some("ok")));
    let (status, v) = app.get("/v1/nope", None).await;
    assert_eq!((status, v["code"].as_str()), (404, Some("NOT_FOUND")));
    let (status, v) = app.get("/v1/me", None).await;
    assert_eq!((status, v["code"].as_str()), (401, Some("UNAUTHORIZED")));
}

#[tokio::test]
async fn signup_me_login_and_duplicates() {
    let app = app!();
    let s = app.signup_personal().await;

    let (status, me) = app.get("/v1/me", Some(&s.access)).await;
    assert_eq!(status, 200, "{me}");

    let (status, v) = app.post("/v1/auth/login", None, json!({"identifier": s.username, "password": "Passw0rdX"})).await;
    assert_eq!(status, 200, "{v}");
    let (status, v) = app.post("/v1/auth/login", None, json!({"identifier": s.username, "password": "WrongPass1"})).await;
    assert_eq!((status, v["code"].as_str()), (401, Some("INVALID_CREDENTIALS")));

    let (status, v) = app
        .post("/v1/auth/signup", None, json!({"name": "Dup", "password": "Passw0rdX", "accountType": "PERSONAL", "username": s.username}))
        .await;
    assert_eq!((status, v["code"].as_str()), (409, Some("USERNAME_TAKEN")));
}

#[tokio::test]
async fn refresh_rotates_and_reuse_revokes_the_family() {
    let app = app!();
    let s = app.signup_personal().await;

    let (status, v) = app.post("/v1/auth/refresh", None, json!({"refreshToken": s.refresh})).await;
    assert_eq!(status, 200, "{v}");
    let second = v["refreshToken"].as_str().unwrap().to_string();
    assert_ne!(second, s.refresh);

    // The first token was already used: presenting it again is treated as theft and kills the whole family.
    let (status, v) = app.post("/v1/auth/refresh", None, json!({"refreshToken": s.refresh})).await;
    assert_eq!((status, v["code"].as_str()), (401, Some("INVALID_REFRESH_TOKEN")));
    let (status, _) = app.post("/v1/auth/refresh", None, json!({"refreshToken": second})).await;
    assert_eq!(status, 401);
}

#[tokio::test]
async fn logout_revokes_the_refresh_token() {
    let app = app!();
    let s = app.signup_personal().await;
    let (status, _) = app.post("/v1/auth/logout", None, json!({"refreshToken": s.refresh})).await;
    assert_eq!(status, 204);
    let (status, _) = app.post("/v1/auth/refresh", None, json!({"refreshToken": s.refresh})).await;
    assert_eq!(status, 401);
}

#[tokio::test]
async fn phone_code_then_password_reset() {
    let app = app!();
    let s = app.signup_personal().await;

    let (status, _) = app.post("/v1/auth/phone/send-code", None, json!({"phone": s.phone})).await;
    assert_eq!(status, 204);
    let code = app.codes.0.lock().unwrap().get(&s.phone).cloned().expect("a code was sent");

    let (status, v) = app.post("/v1/auth/phone/verify", None, json!({"phone": s.phone, "code": "000000"})).await;
    assert_eq!((status, v["code"].as_str()), (400, Some("INVALID_CODE")));
    let (status, v) = app.post("/v1/auth/phone/verify", None, json!({"phone": s.phone, "code": code})).await;
    assert_eq!(status, 200, "{v}");
    let proof = v["verificationToken"].as_str().expect("verificationToken").to_string();

    let (status, v) = app
        .post("/v1/auth/password/reset", None, json!({"identifier": s.phone, "newPassword": "NewPassw0rd", "phoneVerificationToken": proof}))
        .await;
    assert_eq!(status, 200, "{v}");

    // A proof is single-use.
    let (status, v) = app
        .post("/v1/auth/password/reset", None, json!({"identifier": s.phone, "newPassword": "Another1Pass", "phoneVerificationToken": proof}))
        .await;
    assert_eq!((status, v["code"].as_str()), (403, Some("VERIFICATION_REQUIRED")));

    // Old sessions are gone, the old password no longer works, the new one does.
    let (status, _) = app.post("/v1/auth/refresh", None, json!({"refreshToken": s.refresh})).await;
    assert_eq!(status, 401);
    let (status, _) = app.post("/v1/auth/login", None, json!({"identifier": s.username, "password": "Passw0rdX"})).await;
    assert_eq!(status, 401);
    let (status, _) = app.post("/v1/auth/login", None, json!({"identifier": s.username, "password": "NewPassw0rd"})).await;
    assert_eq!(status, 200);
}

#[tokio::test]
async fn sync_push_pull_and_conflict() {
    let app = app!();
    let s = app.signup_personal().await;
    let cid = format!("c-{}", rnd_hex(12));

    let (status, v) = push(&app, &s.access, json!({"clientId": cid, "baseVersion": 0, "op": "upsert", "data": {"name": "A"}})).await;
    assert_eq!(status, 200, "{v}");
    assert_eq!(v["results"][0]["status"], "applied");
    assert_eq!(v["results"][0]["record"]["version"], 1);
    let server_id = v["results"][0]["record"]["serverId"].as_str().unwrap().to_string();

    let (status, v) = push(&app, &s.access, json!({"clientId": cid, "serverId": server_id, "baseVersion": 1, "op": "upsert", "data": {"name": "B"}})).await;
    assert_eq!(status, 200, "{v}");
    assert_eq!(v["results"][0]["status"], "applied");
    assert_eq!(v["results"][0]["record"]["version"], 2);

    // Stale base version with different data: the server keeps its copy and reports a conflict.
    let (_, v) = push(&app, &s.access, json!({"clientId": cid, "serverId": server_id, "baseVersion": 1, "op": "upsert", "data": {"name": "C"}})).await;
    assert_eq!(v["results"][0]["status"], "conflict");
    assert_eq!(v["results"][0]["record"]["data"]["name"], "B");

    let (status, v) = app.get("/v1/sync/teams?since=0&limit=10", Some(&s.access)).await;
    assert_eq!(status, 200, "{v}");
    assert_eq!(v["records"].as_array().map(|r| r.len()), Some(1));
    assert_eq!(v["hasMore"], false);

    // Delete leaves a tombstone; deleting a record that never existed is "gone".
    let (_, v) = push(&app, &s.access, json!({"clientId": cid, "serverId": server_id, "baseVersion": 2, "op": "delete"})).await;
    assert_eq!(v["results"][0]["status"], "applied");
    assert_eq!(v["results"][0]["record"]["deleted"], true);
    let (_, v) = push(&app, &s.access, json!({"clientId": "never-existed", "serverId": "nope", "baseVersion": 1, "op": "delete"})).await;
    assert_eq!(v["results"][0]["status"], "gone");
}

#[tokio::test]
async fn sync_is_private_per_account() {
    let app = app!();
    let a = app.signup_personal().await;
    let b = app.signup_personal().await;
    let cid = format!("c-{}", rnd_hex(12));
    app.post("/v1/sync/teams/push", Some(&a.access), json!({"mutations": [{"clientId": cid, "baseVersion": 0, "op": "upsert", "data": {"name": "Mine"}}]})).await;
    let (_, v) = app.get("/v1/sync/teams?since=0&limit=50", Some(&b.access)).await;
    assert_eq!(v["records"].as_array().map(|r| r.len()), Some(0));
}

#[tokio::test]
async fn wallet_starting_balance_and_test_helper() {
    let app = app!();
    let s = app.signup_personal().await;
    let (status, v) = app.get("/v1/wallet", Some(&s.access)).await;
    assert_eq!((status, v["balanceMinor"].as_i64()), (200, Some(10_000)));
    let (status, v) = app.put("/v1/wallet/test-balance", Some(&s.access), json!({"balanceMinor": 5_000})).await;
    assert_eq!((status, v["balanceMinor"].as_i64()), (200, Some(5_000)));
    let (status, v) = app.put("/v1/wallet/test-balance", Some(&s.access), json!({"balanceMinor": -1})).await;
    assert_eq!((status, v["code"].as_str()), (400, Some("INVALID_AMOUNT")));
}

/// Beacon -> intent -> claim -> accept moves the money from the payer to the merchant.
#[tokio::test]
async fn proximity_payment_moves_money() {
    let app = app!();
    let partner = app.signup_partner().await;
    let payer = app.signup_personal().await;

    let (status, beacon) = app.post("/v1/proximity/beacon", Some(&partner.access), json!({})).await;
    assert_eq!(status, 200, "{beacon}");

    let (status, intent) = app
        .post(
            "/v1/proximity/intents",
            Some(&payer.access),
            json!({"amountMinor": 1_500, "merchantHandle": beacon["handle"], "merchantNonce": beacon["nonce"], "rssi": -50}),
        )
        .await;
    assert_eq!(status, 200, "{intent}");
    assert_eq!(intent["status"], "CREATED");
    let intent_id = intent["intentId"].as_str().unwrap().to_string();

    let (status, claimed) = app.post("/v1/proximity/intents/claim", Some(&partner.access), json!({"beaconId": intent["beaconId"], "rssi": -50})).await;
    assert_eq!(status, 200, "{claimed}");
    assert_eq!(claimed["status"], "CLAIMED");

    let (status, done) = app.post(&format!("/v1/proximity/intents/{intent_id}/accept"), Some(&partner.access), json!({})).await;
    assert_eq!(status, 200, "{done}");
    assert_eq!(done["status"], "COMPLETED");

    // Accepting twice is harmless and does not move money again.
    let (status, _) = app.post(&format!("/v1/proximity/intents/{intent_id}/accept"), Some(&partner.access), json!({})).await;
    assert_eq!(status, 200);

    let (_, w) = app.get("/v1/wallet", Some(&payer.access)).await;
    assert_eq!(w["balanceMinor"].as_i64(), Some(8_500));
    let (_, w) = app.get("/v1/wallet", Some(&partner.access)).await;
    assert_eq!(w["balanceMinor"].as_i64(), Some(1_500));
}

#[tokio::test]
async fn proximity_rejects_far_poor_and_wrong_accounts() {
    let app = app!();
    let partner = app.signup_partner().await;
    let payer = app.signup_personal().await;
    let (_, beacon) = app.post("/v1/proximity/beacon", Some(&partner.access), json!({})).await;
    let intent = |amount: i64, rssi: i64| {
        json!({"amountMinor": amount, "merchantHandle": beacon["handle"], "merchantNonce": beacon["nonce"], "rssi": rssi})
    };

    let (status, v) = app.post("/v1/proximity/intents", Some(&payer.access), intent(100, -95)).await;
    assert_eq!((status, v["code"].as_str()), (400, Some("TOO_FAR")));

    let (status, v) = app.post("/v1/proximity/intents", Some(&payer.access), intent(100_000, -50)).await;
    assert_eq!((status, v["code"].as_str()), (409, Some("INSUFFICIENT_FUNDS")));

    // Only PARTNER accounts issue beacons, only PERSONAL accounts pay.
    let (status, v) = app.post("/v1/proximity/beacon", Some(&payer.access), json!({})).await;
    assert_eq!((status, v["code"].as_str()), (403, Some("NOT_ALLOWED")));
    let (status, v) = app.post("/v1/proximity/intents", Some(&partner.access), intent(100, -50)).await;
    assert_eq!((status, v["code"].as_str()), (403, Some("NOT_ALLOWED")));

    // A nonce nobody issued is refused.
    let (status, v) = app
        .post("/v1/proximity/intents", Some(&payer.access), json!({"amountMinor": 100, "merchantHandle": beacon["handle"], "merchantNonce": "AAAAAAAAAAA", "rssi": -50}))
        .await;
    assert_eq!((status, v["code"].as_str()), (400, Some("INVALID_TOKEN")));
}

#[tokio::test]
async fn migrations_are_recorded_and_rerunnable() {
    let app = app!();
    backend_rust::db::init(&app.pool).await.expect("running the migrations twice must be a no-op");
    let n: i64 = sqlx::query_scalar("SELECT COUNT(*) FROM _sqlx_migrations WHERE success").fetch_one(&app.pool).await.unwrap();
    assert!(n >= 1);
}
