//! `/v1/wallet` — port of the wallet router in `backend/app/routers/payments.py`.

use axum::{
    body::Bytes,
    extract::State,
    routing::{get, put},
    Json, Router,
};
use serde_json::{json, Value};

use crate::deps::{AppState, CurrentUser};
use crate::errors::ApiError;
use crate::payments::{self, Wallet};
use crate::schemas::{parse_json, Issues};

pub fn router() -> Router<AppState> {
    Router::new().route("/v1/wallet", get(wallet)).route("/v1/wallet/test-balance", put(set_test_balance))
}

fn out(w: &Wallet) -> Json<Value> {
    Json(json!({"balanceMinor": w.balance_minor, "currency": w.currency}))
}

async fn wallet(State(st): State<AppState>, CurrentUser(user): CurrentUser) -> Result<Json<Value>, ApiError> {
    Ok(out(&payments::get_wallet(&st.pool, &user, &st.settings).await?))
}

async fn set_test_balance(State(st): State<AppState>, CurrentUser(user): CurrentUser, body: Bytes) -> Result<Json<Value>, ApiError> {
    let v = parse_json(&body);
    let Some(obj) = v.as_object() else { return Err(ApiError::request_validation(vec![])) };
    let mut issues = Issues::default();
    let minor = issues.req_int(obj, "balanceMinor");
    issues.finish()?;
    let minor = minor.ok_or_else(ApiError::internal)?;
    Ok(out(&payments::set_test_balance(&st.pool, &user, minor, &st.settings).await?))
}
