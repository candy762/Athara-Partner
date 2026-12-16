//! `/v1/me/*` — port of `backend/app/routers/me.py` (profile text, account deletion, pictures).

use axum::{
    body::Bytes,
    extract::{multipart::MultipartError, multipart::MultipartRejection, DefaultBodyLimit, Multipart, Path, State},
    http::{header, HeaderMap, HeaderValue, StatusCode},
    response::{IntoResponse, Response},
    routing::get,
    Json, Router,
};
use rand::RngCore;

use crate::db::now;
use crate::deps::{AppState, CurrentUser};
use crate::errors::{ApiError, Issue};
use crate::images::{self, Column, Kind};
use crate::models::User;
use crate::schemas::{parse_json, ProfileIn};
use crate::users::{user_dto, UserOut};
use crate::validators::{self as v, generic, Collector};

pub fn router(max_photo_bytes: usize) -> Router<AppState> {
    Router::new()
        .route("/v1/me", get(me).patch(update_me).delete(delete_me))
        .route(
            "/v1/me/photo/:kind",
            get(get_photo)
                .put(put_photo)
                .delete(delete_photo)
                // room for the multipart envelope; the file itself is capped at max_photo_bytes below
                .layer(DefaultBodyLimit::max(max_photo_bytes + 64 * 1024)),
        )
}

fn not_found() -> ApiError {
    ApiError::new(404, "NOT_FOUND")
}

fn kind_or_404(name: &str) -> Result<Kind, ApiError> {
    images::kind(name).ok_or_else(not_found)
}

fn photo_key(user_id: &str, kind: &Kind) -> String {
    let ext = if kind.png { "png" } else { "jpg" };
    format!("{user_id}/{}.{ext}", kind.name)
}

fn etag_of(user: &User, col: Column) -> &Option<String> {
    match col {
        Column::Photo => &user.photo_etag,
        Column::Cover => &user.cover_etag,
        Column::Logo => &user.logo_etag,
        Column::Label => &user.label_etag,
    }
}

fn set_etag(user: &mut User, col: Column, value: Option<String>) {
    match col {
        Column::Photo => user.photo_etag = value,
        Column::Cover => user.cover_etag = value,
        Column::Logo => user.logo_etag = value,
        Column::Label => user.label_etag = value,
    }
}

/// Stores the new version tag (or clears it) and bumps `updated_at`.
async fn save_etag(st: &AppState, user_id: &str, col: Column, etag: Option<&str>, t: i64) -> Result<(), ApiError> {
    let sql = match col {
        Column::Photo => "UPDATE users SET photo_etag = $1, updated_at = $2 WHERE id = $3",
        Column::Cover => "UPDATE users SET cover_etag = $1, updated_at = $2 WHERE id = $3",
        Column::Logo => "UPDATE users SET logo_etag = $1, updated_at = $2 WHERE id = $3",
        Column::Label => "UPDATE users SET label_etag = $1, updated_at = $2 WHERE id = $3",
    };
    sqlx::query(sql).bind(etag).bind(t).bind(user_id).execute(&st.pool).await?;
    Ok(())
}

async fn me(State(st): State<AppState>, CurrentUser(user): CurrentUser) -> Json<UserOut> {
    Json(user_dto(&user, &st.settings))
}

async fn update_me(
    State(st): State<AppState>,
    CurrentUser(mut user): CurrentUser,
    body: Bytes,
) -> Result<Json<UserOut>, ApiError> {
    let b = ProfileIn::parse(&parse_json(&body))?;
    let mut c = Collector::default();
    // Replaces both fields: an omitted/null value clears it.
    let about = c.run(v::short(b.about.as_deref(), "about", 500, true)).flatten();
    let location = c.run(v::short(b.location.as_deref(), "location", 120, false)).flatten();
    c.finish()?;
    let t = now();
    sqlx::query("UPDATE users SET about = $1, location = $2, updated_at = $3 WHERE id = $4")
        .bind(&about)
        .bind(&location)
        .bind(t)
        .bind(&user.id)
        .execute(&st.pool)
        .await?;
    user.about = about;
    user.location = location;
    user.updated_at = t;
    Ok(Json(user_dto(&user, &st.settings)))
}

async fn delete_me(State(st): State<AppState>, CurrentUser(user): CurrentUser) -> Result<StatusCode, ApiError> {
    // Rows that reference the user are removed by ON DELETE CASCADE.
    sqlx::query("DELETE FROM users WHERE id = $1").bind(&user.id).execute(&st.pool).await?;
    // A failure is logged by the storage client and only leaves orphaned objects behind.
    let _ = st.storage.delete_prefix(&format!("{}/", user.id)).await;
    Ok(StatusCode::NO_CONTENT)
}

/// Result of evaluating a `Range` header against a file of `size` bytes.
#[derive(Debug, PartialEq, Eq)]
pub(crate) enum ByteRange {
    /// No usable range: send the whole file (absent, malformed, non-`bytes` or multi-range headers are ignored).
    Whole,
    /// Inclusive `start..=end`, already clamped to the file.
    Part(u64, u64),
    /// Range starts beyond the end of the file (416).
    Unsatisfiable,
}

pub(crate) fn parse_range(header: &str, size: u64) -> ByteRange {
    let Some((unit, spec)) = header.split_once('=') else { return ByteRange::Whole };
    if !unit.trim().eq_ignore_ascii_case("bytes") || spec.contains(',') || size == 0 {
        return ByteRange::Whole;
    }
    let Some((a, b)) = spec.trim().split_once('-') else { return ByteRange::Whole };
    let (a, b) = (a.trim(), b.trim());
    if a.is_empty() {
        // suffix range: the last `n` bytes
        let Ok(n) = b.parse::<u64>() else { return ByteRange::Whole };
        if n == 0 {
            return ByteRange::Unsatisfiable;
        }
        return ByteRange::Part(size.saturating_sub(n), size - 1);
    }
    let Ok(start) = a.parse::<u64>() else { return ByteRange::Whole };
    let end = if b.is_empty() {
        size - 1
    } else {
        match b.parse::<u64>() {
            Ok(e) => e.min(size - 1),
            Err(_) => return ByteRange::Whole,
        }
    };
    if start >= size {
        return ByteRange::Unsatisfiable;
    }
    if end < start {
        return ByteRange::Whole;
    }
    ByteRange::Part(start, end)
}

pub(crate) fn set_header(res: &mut Response, name: header::HeaderName, value: &str) {
    if let Ok(v) = HeaderValue::from_str(value) {
        res.headers_mut().insert(name, v);
    }
}

async fn get_photo(
    State(st): State<AppState>,
    CurrentUser(user): CurrentUser,
    Path(kind_name): Path<String>,
    headers: HeaderMap,
) -> Result<Response, ApiError> {
    let kind = kind_or_404(&kind_name)?;
    let col = kind.column.ok_or_else(not_found)?;
    if etag_of(&user, col).is_none() {
        return Err(not_found());
    }
    let key = photo_key(&user.id, &kind);
    let info = st.storage.head(&key).await?.ok_or_else(not_found)?;
    let bytes = st.storage.get(&key, None).await?.bytes().await.map_err(|_| ApiError::internal())?.to_vec();
    let size = bytes.len() as u64;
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

    let mut res = match outcome {
        ByteRange::Unsatisfiable => {
            let mut r = StatusCode::RANGE_NOT_SATISFIABLE.into_response();
            set_header(&mut r, header::CONTENT_RANGE, &format!("bytes */{size}"));
            return Ok(r);
        }
        ByteRange::Part(start, end) => {
            let mut r = (StatusCode::PARTIAL_CONTENT, bytes[start as usize..=end as usize].to_vec()).into_response();
            set_header(&mut r, header::CONTENT_RANGE, &format!("bytes {start}-{end}/{size}"));
            r
        }
        ByteRange::Whole => bytes.into_response(),
    };
    set_header(&mut res, header::CONTENT_TYPE, if kind.png { "image/png" } else { "image/jpeg" });
    set_header(&mut res, header::CACHE_CONTROL, "private, max-age=86400");
    set_header(&mut res, header::ETAG, &etag);
    set_header(&mut res, header::ACCEPT_RANGES, "bytes");
    if let Some(lm) = &last_modified {
        set_header(&mut res, header::LAST_MODIFIED, lm);
    }
    Ok(res)
}

fn multipart_error(e: MultipartError) -> ApiError {
    if e.status() == StatusCode::PAYLOAD_TOO_LARGE {
        ApiError::new(413, "PAYLOAD_TOO_LARGE")
    } else {
        ApiError::request_validation(vec![])
    }
}

async fn put_photo(
    State(st): State<AppState>,
    CurrentUser(mut user): CurrentUser,
    Path(kind_name): Path<String>,
    multipart: Result<Multipart, MultipartRejection>,
) -> Result<Json<UserOut>, ApiError> {
    let missing = || {
        ApiError::request_validation(vec![Issue {
            field: "file".into(),
            code: "REQUIRED".into(),
            message: generic("REQUIRED", "file"),
        }])
    };
    let mut mp = multipart.map_err(|_| missing())?;
    let max = st.settings.max_photo_bytes;
    let mut raw: Option<Vec<u8>> = None;
    while let Some(mut field) = mp.next_field().await.map_err(multipart_error)? {
        if field.name() != Some("file") {
            continue;
        }
        let mut buf: Vec<u8> = Vec::new();
        while let Some(chunk) = field.chunk().await.map_err(multipart_error)? {
            buf.extend_from_slice(&chunk);
            if buf.len() > max {
                return Err(ApiError::new(413, "PAYLOAD_TOO_LARGE"));
            }
        }
        raw = Some(buf);
        break;
    }
    let raw = raw.ok_or_else(missing)?;
    let kind = kind_or_404(&kind_name)?;

    let out = tokio::task::spawn_blocking(move || images::process(&raw, &kind))
        .await
        .map_err(|_| ApiError::internal())?
        .map_err(|_| ApiError::new(400, "INVALID_IMAGE"))?;

    let col = kind.column.ok_or_else(not_found)?;
    let content_type = if kind.png { "image/png" } else { "image/jpeg" };
    st.storage.put(&photo_key(&user.id, &kind), out, content_type).await?;

    let t = now();
    let mut b = [0u8; 6];
    rand::thread_rng().fill_bytes(&mut b);
    let etag = hex::encode(b);
    save_etag(&st, &user.id, col, Some(&etag), t).await?;
    set_etag(&mut user, col, Some(etag));
    user.updated_at = t;
    Ok(Json(user_dto(&user, &st.settings)))
}

async fn delete_photo(
    State(st): State<AppState>,
    CurrentUser(mut user): CurrentUser,
    Path(kind_name): Path<String>,
) -> Result<Json<UserOut>, ApiError> {
    let kind = kind_or_404(&kind_name)?;
    let col = kind.column.ok_or_else(not_found)?;
    if etag_of(&user, col).is_none() {
        return Err(not_found());
    }
    let t = now();
    save_etag(&st, &user.id, col, None, t).await?;
    let _ = st.storage.delete(&photo_key(&user.id, &kind)).await;
    set_etag(&mut user, col, None);
    user.updated_at = t;
    Ok(Json(user_dto(&user, &st.settings)))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ranges() {
        assert_eq!(parse_range("bytes=0-9", 100), ByteRange::Part(0, 9));
        assert_eq!(parse_range("bytes=90-", 100), ByteRange::Part(90, 99));
        assert_eq!(parse_range("bytes=-10", 100), ByteRange::Part(90, 99));
        assert_eq!(parse_range("bytes=-500", 100), ByteRange::Part(0, 99));
        assert_eq!(parse_range("bytes=50-5000", 100), ByteRange::Part(50, 99));
        assert_eq!(parse_range("bytes=100-", 100), ByteRange::Unsatisfiable);
        assert_eq!(parse_range("bytes=-0", 100), ByteRange::Unsatisfiable);
        assert_eq!(parse_range("bytes=9-1", 100), ByteRange::Whole);
        assert_eq!(parse_range("items=0-1", 100), ByteRange::Whole);
        assert_eq!(parse_range("bytes=0-1,5-6", 100), ByteRange::Whole);
        assert_eq!(parse_range("garbage", 100), ByteRange::Whole);
        assert_eq!(parse_range("bytes=a-b", 100), ByteRange::Whole);
    }
}
