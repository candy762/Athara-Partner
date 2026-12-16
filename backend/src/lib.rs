//! Athara backend: `/v1/auth`, `/v1/me`, `/v1/sync`, `/v1/wallet`, `/v1/proximity`, `/v1/partner` and `/v1/feed`/`/v1/posts` (Axum + sqlx + PostgreSQL).

pub mod partner;
pub mod config;
pub mod db;
pub mod deps;
pub mod errors;
pub mod google;
pub mod images;
pub mod models;
pub mod otp;
pub mod payments;
pub mod phone;
pub mod posts;
pub mod proximity;
pub mod proximity_rules;
pub mod ratelimit;
pub mod routes;
pub mod sanitize;
pub mod schemas;
pub mod security;
pub mod storage;
pub mod sync;
pub mod users;
pub mod validators;

use axum::{
    extract::State,
    http::{header::ALLOW, StatusCode},
    middleware,
    response::{IntoResponse, Response},
    routing::get,
    Json, Router,
};
use serde_json::{json, Value};

use crate::deps::AppState;
use crate::errors::ApiError;

async fn health(State(st): State<AppState>) -> Result<Json<Value>, ApiError> {
    sqlx::query_scalar::<_, i32>("SELECT 1").fetch_one(&st.pool).await?;
    Ok(Json(json!({"status": "ok"})))
}

async fn not_found() -> ApiError {
    ApiError::new(404, "NOT_FOUND")
}

/// Gives framework-generated 405/413 responses the same `{"code": ...}` JSON body as every other error.
async fn json_errors(res: Response) -> Response {
    let code = match res.status() {
        StatusCode::METHOD_NOT_ALLOWED => "METHOD_NOT_ALLOWED",
        StatusCode::PAYLOAD_TOO_LARGE => "PAYLOAD_TOO_LARGE",
        _ => return res,
    };
    let allow = res.headers().get(ALLOW).cloned();
    let mut out = ApiError::new(res.status().as_u16(), code).into_response();
    if let Some(a) = allow {
        out.headers_mut().insert(ALLOW, a);
    }
    out
}

pub fn build_router(state: AppState) -> Router {
    let max_photo_bytes = state.settings.max_photo_bytes;
    let max_post_request_bytes = state.settings.max_post_request_bytes;
    Router::new()
        .route("/health", get(health))
        .nest("/v1/auth", routes::auth::router())
        .merge(routes::me::router(max_photo_bytes))
        .merge(routes::partner::router(max_post_request_bytes))
        .merge(routes::showcase::router(max_photo_bytes))
        .merge(routes::sync::router())
        .merge(routes::wallet::router())
        .merge(routes::proximity::router())
        .fallback(not_found)
        .layer(middleware::map_response(json_errors))
        .with_state(state)
}
