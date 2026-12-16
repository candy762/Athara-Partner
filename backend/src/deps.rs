use std::convert::Infallible;
use std::net::SocketAddr;
use std::sync::Arc;

use axum::async_trait;
use axum::extract::{ConnectInfo, FromRequestParts};
use axum::http::{header::AUTHORIZATION, request::Parts};
use sqlx::PgPool;

use crate::config::Settings;
use crate::errors::ApiError;
use crate::google::GoogleVerifier;
use crate::models::User;
use crate::otp::OtpSender;
use crate::ratelimit::Limiters;
use crate::security::decode_access_token;
use crate::storage::Storage;
use crate::users;

#[derive(Clone)]
pub struct AppState {
    pub pool: PgPool,
    pub settings: Arc<Settings>,
    pub storage: Arc<Storage>,
    pub limiters: Arc<Limiters>,
    pub otp: Arc<dyn OtpSender>,
    pub google: Arc<GoogleVerifier>,
}

/// Caller IP; honours the first X-Forwarded-For entry only when TRUST_PROXY=true.
pub struct ClientIp(pub String);

#[async_trait]
impl FromRequestParts<AppState> for ClientIp {
    type Rejection = Infallible;

    async fn from_request_parts(parts: &mut Parts, state: &AppState) -> Result<Self, Self::Rejection> {
        if state.settings.trust_proxy {
            let forwarded = parts.headers.get("x-forwarded-for").and_then(|v| v.to_str().ok()).unwrap_or("");
            if !forwarded.is_empty() {
                return Ok(ClientIp(forwarded.split(',').next().unwrap_or("").trim().to_string()));
            }
        }
        let ip = parts
            .extensions
            .get::<ConnectInfo<SocketAddr>>()
            .map(|c| c.0.ip().to_string())
            .unwrap_or_else(|| "unknown".into());
        Ok(ClientIp(ip))
    }
}

/// The authenticated user, from `Authorization: Bearer <access token>`. Add it as a handler argument to
/// protect a route (401 UNAUTHORIZED otherwise). Not used by the auth routes themselves; it exists so the
/// remaining Python routers can be ported on top of it.
pub struct CurrentUser(pub User);

#[async_trait]
impl FromRequestParts<AppState> for CurrentUser {
    type Rejection = ApiError;

    async fn from_request_parts(parts: &mut Parts, state: &AppState) -> Result<Self, Self::Rejection> {
        let unauthorized = || ApiError::new(401, "UNAUTHORIZED");
        let header = parts.headers.get(AUTHORIZATION).and_then(|v| v.to_str().ok()).ok_or_else(unauthorized)?;
        let (scheme, token) = header.split_once(' ').ok_or_else(unauthorized)?;
        let token = token.trim();
        if !scheme.eq_ignore_ascii_case("bearer") || token.is_empty() {
            return Err(unauthorized());
        }
        let user_id = decode_access_token(token, &state.settings)?;
        let mut conn = state.pool.acquire().await?;
        users::get_by_id(&mut conn, &user_id).await?.map(CurrentUser).ok_or_else(unauthorized)
    }
}
