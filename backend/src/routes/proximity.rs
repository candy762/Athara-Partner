//! `/v1/proximity/*` — port of `backend/app/routers/proximity.py`.

use axum::{
    body::Bytes,
    extract::{Path, State},
    routing::{get, post},
    Json, Router,
};
use serde_json::{json, Value};

use crate::deps::{AppState, CurrentUser};
use crate::errors::ApiError;
use crate::proximity as svc;
use crate::schemas::{parse_json, Issues};

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/v1/proximity/beacon", post(beacon))
        .route("/v1/proximity/intents", post(create))
        .route("/v1/proximity/intents/claim", post(claim))
        .route("/v1/proximity/inbox", get(inbox))
        .route("/v1/proximity/intents/:intent_id/accept", post(accept))
        .route("/v1/proximity/intents/:intent_id/decline", post(cancel))
        .route("/v1/proximity/intents/:intent_id/cancel", post(cancel))
        .route("/v1/proximity/intents/:intent_id", get(status))
}

async fn beacon(State(st): State<AppState>, CurrentUser(user): CurrentUser) -> Result<Json<Value>, ApiError> {
    st.limiters.prox_beacon.check(&user.id)?;
    Ok(Json(svc::issue_beacon(&st.pool, &user, &st.settings).await?))
}

async fn create(State(st): State<AppState>, CurrentUser(user): CurrentUser, body: Bytes) -> Result<Json<Value>, ApiError> {
    // Mirrors `IntentCreateIn`.
    let v = parse_json(&body);
    let Some(obj) = v.as_object() else { return Err(ApiError::request_validation(vec![])) };
    let mut issues = Issues::default();
    let amount_minor = issues.req_int(obj, "amountMinor");
    let currency = issues.def_str(obj, "currency", Some(8), "PHP");
    let handle = issues.req_str(obj, "merchantHandle", Some(16));
    let nonce = issues.req_str(obj, "merchantNonce", Some(32));
    let rssi = issues.req_int(obj, "rssi");
    let reduced_mode = issues.def_bool(obj, "reducedMode");
    issues.finish()?;
    let (Some(amount_minor), Some(handle), Some(nonce), Some(rssi)) = (amount_minor, handle, nonce, rssi) else {
        return Err(ApiError::internal());
    };
    st.limiters.prox_intent.check(&user.id)?;
    Ok(Json(svc::create_intent(&st.pool, &user, amount_minor, &currency, &handle, &nonce, rssi, reduced_mode, &st.settings).await?))
}

async fn claim(State(st): State<AppState>, CurrentUser(user): CurrentUser, body: Bytes) -> Result<Json<Value>, ApiError> {
    // Mirrors `IntentClaimIn`.
    let v = parse_json(&body);
    let Some(obj) = v.as_object() else { return Err(ApiError::request_validation(vec![])) };
    let mut issues = Issues::default();
    let beacon_id = issues.opt_str(obj, "beaconId", Some(32));
    let rssi = issues.opt_int(obj, "rssi");
    let intent_id = issues.opt_str(obj, "intentId", Some(128));
    issues.finish()?;
    st.limiters.prox_claim.check(&user.id)?;
    Ok(Json(svc::claim(&st.pool, &user, beacon_id.as_deref(), intent_id.as_deref(), rssi, &st.settings).await?))
}

async fn inbox(State(st): State<AppState>, CurrentUser(user): CurrentUser) -> Result<Json<Value>, ApiError> {
    st.limiters.prox_poll.check(&user.id)?;
    Ok(Json(json!({"requests": svc::inbox(&st.pool, &user).await?})))
}

async fn accept(State(st): State<AppState>, CurrentUser(user): CurrentUser, Path(intent_id): Path<String>) -> Result<Json<Value>, ApiError> {
    Ok(Json(svc::accept(&st.pool, &user, &intent_id, &st.settings).await?))
}

async fn cancel(State(st): State<AppState>, CurrentUser(user): CurrentUser, Path(intent_id): Path<String>) -> Result<Json<Value>, ApiError> {
    Ok(Json(svc::cancel(&st.pool, &user, &intent_id).await?))
}

async fn status(State(st): State<AppState>, CurrentUser(user): CurrentUser, Path(intent_id): Path<String>) -> Result<Json<Value>, ApiError> {
    st.limiters.prox_poll.check(&user.id)?;
    Ok(Json(svc::get_intent(&st.pool, &user, &intent_id).await?))
}
