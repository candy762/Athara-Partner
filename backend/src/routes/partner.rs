//! `/v1/partner/*`, `/v1/feed/posts` and `/v1/posts/{id}/media/{id}` — port of `backend/app/routers/partner.py`
//! and `backend/app/routers/posts.py`.

use std::collections::HashMap;

use axum::{
    body::{Body, Bytes},
    extract::{
        multipart::{Multipart, MultipartRejection},
        rejection::QueryRejection,
        DefaultBodyLimit, Path, Query, State,
    },
    http::{header, HeaderMap, StatusCode},
    response::Response,
    routing::{get, patch, post},
    Json, Router,
};
use serde_json::Value;

use crate::partner as svc;
use crate::deps::{AppState, CurrentUser};
use crate::errors::ApiError;
use crate::posts;
use crate::routes::me::{parse_range, set_header, ByteRange};
use crate::schemas::Issues;

/// Room for the multipart envelope on top of the byte budget of the files themselves.
const MULTIPART_OVERHEAD: usize = 1024 * 1024;

pub fn router(max_post_request_bytes: usize) -> Router<AppState> {
    Router::new()
        .route("/v1/partner/dashboard", get(dashboard))
        .route("/v1/partner/bookings/upcoming", get(upcoming))
        .route("/v1/partner/activity", get(activity))
        .route("/v1/partner/reviews", get(reviews))
        .route("/v1/partner/demo-data", post(demo_data))
        .route("/v1/partner/posts", post(create_post).layer(DefaultBodyLimit::max(max_post_request_bytes.saturating_add(MULTIPART_OVERHEAD))))
        .route("/v1/partner/posts/recent", get(recent_posts))
        .route("/v1/partner/posts/:post_id", patch(update_post))
        .route("/v1/feed/posts", get(feed))
        .route("/v1/partners/:partner_id/logo", get(partner_logo))
        .route("/v1/posts/:post_id/media/:media_id", get(post_media))
}

type Params = Result<Query<HashMap<String, String>>, QueryRejection>;

fn params(q: Params) -> HashMap<String, String> {
    q.map(|Query(q)| q).unwrap_or_default()
}

/// Pydantic-style lax integer from a query string: whitespace is trimmed, `"5.0"` is accepted.
fn lax_query_int(raw: &str) -> Option<i64> {
    let t = raw.trim();
    if let Ok(n) = t.parse::<i64>() {
        return Some(n);
    }
    if !t.contains('.') {
        return None;
    }
    let f: f64 = t.parse().ok()?;
    (f.is_finite() && f.fract() == 0.0 && f.abs() < 9e15).then_some(f as i64)
}

/// `Query(default, ge=min, le=max)`: records `WRONG_TYPE` for `name` and returns the default when it does not fit.
fn int_param(q: &HashMap<String, String>, name: &str, default: i64, min: i64, max: i64, issues: &mut Issues) -> i64 {
    match q.get(name) {
        None => default,
        Some(raw) => match lax_query_int(raw) {
            Some(n) if (min..=max).contains(&n) => n,
            _ => {
                issues.push(name, "WRONG_TYPE");
                default
            }
        },
    }
}

/// `Query(default, max_length=max)`.
fn str_param<'a>(q: &'a HashMap<String, String>, name: &str, max_len: usize, issues: &mut Issues) -> Option<&'a str> {
    let v = q.get(name)?;
    if v.chars().count() > max_len {
        issues.push(name, "TOO_LONG");
        return None;
    }
    Some(v.as_str())
}

async fn dashboard(State(st): State<AppState>, CurrentUser(user): CurrentUser, query: Params) -> Result<Json<Value>, ApiError> {
    let q = params(query);
    let mut issues = Issues::default();
    let range = str_param(&q, "range", 8, &mut issues).unwrap_or("30d");
    issues.finish()?;
    Ok(Json(svc::dashboard(&st.pool, &user, range).await?))
}

async fn upcoming(State(st): State<AppState>, CurrentUser(user): CurrentUser, query: Params) -> Result<Json<Value>, ApiError> {
    let q = params(query);
    let mut issues = Issues::default();
    let limit = int_param(&q, "limit", 5, 1, 50, &mut issues);
    issues.finish()?;
    Ok(Json(svc::upcoming_bookings(&st.pool, &user, limit).await?))
}

async fn activity(State(st): State<AppState>, CurrentUser(user): CurrentUser, query: Params) -> Result<Json<Value>, ApiError> {
    let q = params(query);
    let mut issues = Issues::default();
    let limit = int_param(&q, "limit", 10, 1, 50, &mut issues);
    issues.finish()?;
    Ok(Json(svc::activity(&st.pool, &user, limit).await?))
}

async fn reviews(State(st): State<AppState>, CurrentUser(user): CurrentUser, query: Params) -> Result<Json<Value>, ApiError> {
    let q = params(query);
    let mut issues = Issues::default();
    let limit = int_param(&q, "limit", 20, 1, 50, &mut issues);
    let offset = int_param(&q, "offset", 0, 0, 100_000, &mut issues);
    issues.finish()?;
    Ok(Json(svc::reviews(&st.pool, &user, limit, offset).await?))
}

/// Development only (404 in production): fills an empty partner account with sample data.
async fn demo_data(State(st): State<AppState>, CurrentUser(user): CurrentUser) -> Result<StatusCode, ApiError> {
    svc::seed_demo(&st.pool, &user, &st.settings, &st.storage).await?;
    Ok(StatusCode::NO_CONTENT)
}

async fn create_post(
    State(st): State<AppState>,
    CurrentUser(user): CurrentUser,
    multipart: Result<Multipart, MultipartRejection>,
) -> Result<(StatusCode, Json<Value>), ApiError> {
    st.limiters.post_create.check(&user.id)?;
    // A request that is not multipart at all is an empty form (-> EMPTY_POST), like FastAPI's optional form fields.
    let out = posts::create_post(&st, &user, multipart.ok()).await?;
    Ok((StatusCode::CREATED, Json(out)))
}

/// Body: `{"caption": "...", "location"?: "...", "places"?: [{name, latitude, longitude}]}`; a missing or null caption clears it
/// (allowed only while the post still has media). The place fields are left alone unless `location` or `places` is present;
/// when either is, both are replaced by what the body says (`places` first = main, otherwise the plain `location` text).
async fn update_post(
    State(st): State<AppState>,
    CurrentUser(user): CurrentUser,
    Path(post_id): Path<String>,
    body: Bytes,
) -> Result<Json<Value>, ApiError> {
    st.limiters.post_create.check(&user.id)?;
    let json = crate::schemas::parse_json(&body);
    let caption = match json.get("caption") {
        Some(Value::String(c)) => Some(c.as_str()),
        Some(Value::Null) | None if json.is_object() => None,
        _ => return Err(crate::validators::bad("caption", "WRONG_TYPE").into()),
    };
    let place = if json.get("location").is_some() || json.get("places").is_some() {
        let location = match json.get("location") {
            Some(Value::String(l)) => Some(l.as_str()),
            Some(Value::Null) | None => None,
            _ => return Err(crate::validators::bad("location", "WRONG_TYPE").into()),
        };
        Some(posts::PostPlaces::parse(location, json.get("places"))?)
    } else {
        None
    };
    Ok(Json(posts::update_caption(&st.pool, &user, &st.settings, &post_id, caption, place).await?))
}

async fn recent_posts(State(st): State<AppState>, CurrentUser(user): CurrentUser, query: Params) -> Result<Json<Value>, ApiError> {
    let q = params(query);
    let mut issues = Issues::default();
    let limit = int_param(&q, "limit", 1, 1, 10, &mut issues);
    issues.finish()?;
    Ok(Json(posts::recent(&st.pool, &user, &st.settings, limit).await?))
}

/// Public feed for the personal app: any signed-in account can read it.
async fn feed(State(st): State<AppState>, CurrentUser(_user): CurrentUser, query: Params) -> Result<Json<Value>, ApiError> {
    let q = params(query);
    let mut issues = Issues::default();
    let limit = int_param(&q, "limit", 20, 1, 50, &mut issues);
    let before = str_param(&q, "before", 64, &mut issues);
    issues.finish()?;
    Ok(Json(posts::feed(&st.pool, &st.settings, limit, before).await?))
}

/// A partner's logo, readable by any signed-in account (the feed header shows it). Only PARTNER accounts are served, and the
/// file path is built from the id stored in the database, never from the URL text.
async fn partner_logo(
    State(st): State<AppState>,
    CurrentUser(_user): CurrentUser,
    Path(partner_id): Path<String>,
) -> Result<Response, ApiError> {
    let not_found = || ApiError::new(404, "NOT_FOUND");
    let mut conn = st.pool.acquire().await?;
    let partner = crate::users::get_by_id(&mut conn, &partner_id).await?.filter(|u| u.account_type == "PARTNER").ok_or_else(not_found)?;
    drop(conn);
    if partner.logo_etag.is_none() {
        return Err(not_found());
    }
    let key = format!("{}/logo.png", partner.id);
    let info = st.storage.head(&key).await?.ok_or_else(not_found)?;
    let upstream = st.storage.get(&key, None).await?;
    let mut res = Response::new(Body::from_stream(upstream.bytes_stream()));
    set_header(&mut res, header::CONTENT_TYPE, "image/png");
    // The URL carries `?v=<tag>`, so a changed logo gets a new URL and this one can be cached for a long time.
    set_header(&mut res, header::CACHE_CONTROL, "private, max-age=86400");
    set_header(&mut res, header::CONTENT_LENGTH, &info.size.to_string());
    set_header(&mut res, header::ETAG, &info.etag);
    if let Some(lm) = &info.last_modified {
        set_header(&mut res, header::LAST_MODIFIED, lm);
    }
    Ok(res)
}

/// Streams a post's media file with `Range` support (video players seek with it). Ids are never reused, so the file behind
/// a URL never changes and can be cached for a year.
async fn post_media(
    State(st): State<AppState>,
    CurrentUser(_user): CurrentUser,
    Path((post_id, media_id)): Path<(String, String)>,
    headers: HeaderMap,
) -> Result<Response, ApiError> {
    let not_found = || ApiError::new(404, "NOT_FOUND");
    let (partner_id, mime) = posts::find_media(&st.pool, &post_id, &media_id).await?.ok_or_else(not_found)?;
    let key = posts::media_key(&partner_id, &post_id, &media_id, &mime).ok_or_else(not_found)?;
    let info = st.storage.head(&key).await?.ok_or_else(not_found)?;
    let size = info.size;
    let etag = info.etag;
    let last_modified = info.last_modified;

    // `If-Range` only honours the range when it names the current version (ETag or Last-Modified).
    let if_range_ok = match headers.get(header::IF_RANGE).and_then(|v| v.to_str().ok()) {
        None => true,
        Some(v) => v == etag || last_modified.as_deref() == Some(v),
    };
    let outcome = match headers.get(header::RANGE).and_then(|v| v.to_str().ok()) {
        Some(r) if if_range_ok => parse_range(r, size),
        _ => ByteRange::Whole,
    };

    let (status, start, len) = match outcome {
        ByteRange::Unsatisfiable => {
            let mut r = Response::new(Body::empty());
            *r.status_mut() = StatusCode::RANGE_NOT_SATISFIABLE;
            set_header(&mut r, header::CONTENT_RANGE, &format!("bytes */{size}"));
            return Ok(r);
        }
        ByteRange::Part(start, end) => (StatusCode::PARTIAL_CONTENT, start, end - start + 1),
        ByteRange::Whole => (StatusCode::OK, 0, size),
    };

    let range = (status == StatusCode::PARTIAL_CONTENT).then(|| (start, start + len - 1));
    let upstream = st.storage.get(&key, range).await?;
    let mut res = Response::new(Body::from_stream(upstream.bytes_stream()));
    *res.status_mut() = status;
    if status == StatusCode::PARTIAL_CONTENT {
        set_header(&mut res, header::CONTENT_RANGE, &format!("bytes {start}-{}/{size}", start + len - 1));
    }
    set_header(&mut res, header::CONTENT_TYPE, &mime);
    set_header(&mut res, header::CONTENT_LENGTH, &len.to_string());
    set_header(&mut res, header::CACHE_CONTROL, "private, max-age=31536000, immutable");
    set_header(&mut res, header::ETAG, &etag);
    set_header(&mut res, header::ACCEPT_RANGES, "bytes");
    if let Some(lm) = &last_modified {
        set_header(&mut res, header::LAST_MODIFIED, lm);
    }
    Ok(res)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn q(pairs: &[(&str, &str)]) -> HashMap<String, String> {
        pairs.iter().map(|(k, v)| (k.to_string(), v.to_string())).collect()
    }

    #[test]
    fn lax_ints() {
        assert_eq!(lax_query_int("5"), Some(5));
        assert_eq!(lax_query_int(" 5 "), Some(5));
        assert_eq!(lax_query_int("5.0"), Some(5));
        assert_eq!(lax_query_int("5.5"), None);
        assert_eq!(lax_query_int(""), None);
        assert_eq!(lax_query_int("abc"), None);
        assert_eq!(lax_query_int("1e3"), None);
        assert_eq!(lax_query_int("nan.0"), None);
    }

    #[test]
    fn int_params_enforce_bounds_and_defaults() {
        let mut issues = Issues::default();
        assert_eq!(int_param(&q(&[]), "limit", 5, 1, 50, &mut issues), 5);
        assert_eq!(int_param(&q(&[("limit", "50")]), "limit", 5, 1, 50, &mut issues), 50);
        assert!(issues.list.is_empty());
        for bad in ["0", "51", "-1", "x"] {
            let mut issues = Issues::default();
            int_param(&q(&[("limit", bad)]), "limit", 5, 1, 50, &mut issues);
            assert_eq!((issues.list[0].field.as_str(), issues.list[0].code.as_str()), ("limit", "WRONG_TYPE"), "{bad}");
        }
    }

    #[test]
    fn offset_may_be_zero_but_not_negative() {
        let mut issues = Issues::default();
        assert_eq!(int_param(&q(&[("offset", "0")]), "offset", 0, 0, 100_000, &mut issues), 0);
        assert!(issues.list.is_empty());
        int_param(&q(&[("offset", "-1")]), "offset", 0, 0, 100_000, &mut issues);
        assert_eq!(issues.list.len(), 1);
    }

    #[test]
    fn string_params_have_a_max_length() {
        let mut issues = Issues::default();
        assert_eq!(str_param(&q(&[("range", "30d")]), "range", 8, &mut issues), Some("30d"));
        assert_eq!(str_param(&q(&[]), "range", 8, &mut issues), None);
        assert!(issues.list.is_empty());
        assert_eq!(str_param(&q(&[("range", "123456789")]), "range", 8, &mut issues), None);
        assert_eq!(issues.list[0].code, "TOO_LONG");
    }
}
