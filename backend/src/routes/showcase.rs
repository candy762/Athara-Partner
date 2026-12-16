//! `/v1/partner/showcase`: the partner's showcase cards (PostgreSQL) and their pictures (MinIO). Private to the owner.

use std::collections::HashSet;

use axum::{
    body::{Body, Bytes},
    extract::{
        multipart::{Multipart, MultipartRejection},
        DefaultBodyLimit, Path, State,
    },
    http::{header, StatusCode},
    response::Response,
    routing::{get, post, put},
    Json, Router,
};
use serde_json::{json, Value};
use sqlx::types::Json as Jsonb;

use crate::db::now;
use crate::deps::{AppState, CurrentUser};
use crate::errors::ApiError;
use crate::images::{self, Kind};
use crate::partner::require_partner;
use crate::routes::me::set_header;
use crate::validators::bad;

const IMAGE: Kind = Kind { name: "showcase", column: None, max_side: 2048, png: false };
const MAX_CARDS: i64 = 500;
const MAX_IMAGES: i64 = 3000;
const MAX_CARD_IMAGES: usize = 60;
const MAX_DATA_BYTES: usize = 16 * 1024;

pub fn router(max_photo_bytes: usize) -> Router<AppState> {
    Router::new()
        .route("/v1/partner/showcase", get(list))
        .route("/v1/partner/showcase/:card_id", put(save).delete(remove))
        .route("/v1/partner/showcase/images", post(upload).layer(DefaultBodyLimit::max(max_photo_bytes.saturating_add(64 * 1024))))
        .route("/v1/partner/showcase/images/:image_id", get(image))
}

fn not_found() -> ApiError {
    ApiError::new(404, "NOT_FOUND")
}

fn image_key(partner_id: &str, image_id: &str) -> String {
    format!("{partner_id}/showcase/{image_id}.jpg")
}

type CardRow = (i64, Jsonb<Value>, Option<String>, Jsonb<Vec<String>>, i64);

async fn list(State(st): State<AppState>, CurrentUser(user): CurrentUser) -> Result<Json<Value>, ApiError> {
    require_partner(&user)?;
    let rows: Vec<CardRow> = sqlx::query_as(
        "SELECT card_id, data, cover_image_id, image_ids, updated_at FROM showcase_cards WHERE partner_id = $1 ORDER BY card_id DESC",
    )
    .bind(&user.id)
    .fetch_all(&st.pool)
    .await?;
    let cards: Vec<Value> = rows
        .into_iter()
        .map(|(id, data, cover, images, updated_at)| {
            json!({"id": id, "data": data.0, "coverImageId": cover, "imageIds": images.0, "updatedAt": updated_at})
        })
        .collect();
    Ok(Json(json!({ "cards": cards })))
}

/// Body: `{"data": {...}, "coverImageId": "..."|null, "imageIds": ["..."]}`. Creates or replaces the card.
async fn save(
    State(st): State<AppState>,
    CurrentUser(user): CurrentUser,
    Path(card_id): Path<i64>,
    body: Bytes,
) -> Result<Json<Value>, ApiError> {
    require_partner(&user)?;
    let body = crate::schemas::parse_json(&body);
    let data = body.get("data").filter(|d| d.is_object()).cloned().ok_or_else(|| ApiError::from(bad("data", "WRONG_TYPE")))?;
    if data.to_string().len() > MAX_DATA_BYTES {
        return Err(bad("data", "TOO_LONG").into());
    }
    let cover = match body.get("coverImageId") {
        None | Some(Value::Null) => None,
        Some(Value::String(s)) => Some(s.clone()),
        _ => return Err(bad("coverImageId", "WRONG_TYPE").into()),
    };
    let image_ids: Vec<String> = match body.get("imageIds") {
        None | Some(Value::Null) => Vec::new(),
        Some(v) => serde_json::from_value(v.clone()).map_err(|_| ApiError::from(bad("imageIds", "WRONG_TYPE")))?,
    };
    if image_ids.len() > MAX_CARD_IMAGES {
        return Err(bad("imageIds", "TOO_LONG").into());
    }

    let wanted: HashSet<String> = image_ids.iter().chain(cover.iter()).cloned().collect();
    let wanted: Vec<String> = wanted.into_iter().collect();
    let (owned,): (i64,) = sqlx::query_as("SELECT count(*) FROM showcase_images WHERE partner_id = $1 AND id = ANY($2)")
        .bind(&user.id)
        .bind(&wanted)
        .fetch_one(&st.pool)
        .await?;
    if owned != wanted.len() as i64 {
        return Err(ApiError::new(400, "UNKNOWN_IMAGE"));
    }

    let (others,): (i64,) = sqlx::query_as("SELECT count(*) FROM showcase_cards WHERE partner_id = $1 AND card_id <> $2")
        .bind(&user.id)
        .bind(card_id)
        .fetch_one(&st.pool)
        .await?;
    if others >= MAX_CARDS {
        return Err(ApiError::new(400, "TOO_MANY_CARDS"));
    }

    let before = images_of(&st, &user.id, card_id).await?;
    let t = now();
    sqlx::query(
        "INSERT INTO showcase_cards (partner_id, card_id, data, cover_image_id, image_ids, updated_at) VALUES ($1, $2, $3, $4, $5, $6) \
         ON CONFLICT (partner_id, card_id) DO UPDATE SET data = $3, cover_image_id = $4, image_ids = $5, updated_at = $6",
    )
    .bind(&user.id)
    .bind(card_id)
    .bind(Jsonb(data))
    .bind(&cover)
    .bind(Jsonb(&image_ids))
    .bind(t)
    .execute(&st.pool)
    .await?;
    drop_unused(&st, &user.id, before).await?;
    Ok(Json(json!({"id": card_id, "updatedAt": t})))
}

async fn remove(State(st): State<AppState>, CurrentUser(user): CurrentUser, Path(card_id): Path<i64>) -> Result<Json<Value>, ApiError> {
    require_partner(&user)?;
    let before = images_of(&st, &user.id, card_id).await?;
    // Deleting a card that is already gone succeeds, so the app can safely retry.
    sqlx::query("DELETE FROM showcase_cards WHERE partner_id = $1 AND card_id = $2")
        .bind(&user.id)
        .bind(card_id)
        .execute(&st.pool)
        .await?;
    drop_unused(&st, &user.id, before).await?;
    Ok(Json(json!({"id": card_id})))
}

async fn images_of(st: &AppState, partner_id: &str, card_id: i64) -> Result<Vec<String>, ApiError> {
    let row: Option<(Option<String>, Jsonb<Vec<String>>)> =
        sqlx::query_as("SELECT cover_image_id, image_ids FROM showcase_cards WHERE partner_id = $1 AND card_id = $2")
            .bind(partner_id)
            .bind(card_id)
            .fetch_optional(&st.pool)
            .await?;
    Ok(row.map(|(cover, images)| images.0.into_iter().chain(cover).collect()).unwrap_or_default())
}

/// Deletes those of `candidates` that no card of this partner refers to any more.
async fn drop_unused(st: &AppState, partner_id: &str, candidates: Vec<String>) -> Result<(), ApiError> {
    if candidates.is_empty() {
        return Ok(());
    }
    let unused: Vec<(String,)> = sqlx::query_as(
        "DELETE FROM showcase_images i WHERE i.partner_id = $1 AND i.id = ANY($2) AND NOT EXISTS (\
         SELECT 1 FROM showcase_cards c WHERE c.partner_id = $1 AND (c.cover_image_id = i.id OR c.image_ids ? i.id)) RETURNING i.id",
    )
    .bind(partner_id)
    .bind(&candidates)
    .fetch_all(&st.pool)
    .await?;
    for (id,) in unused {
        // The row is gone already; a failed object delete only leaves an orphan (logged by the storage client).
        let _ = st.storage.delete(&image_key(partner_id, &id)).await;
    }
    Ok(())
}

/// multipart/form-data with one `file` part. The picture is re-encoded to JPEG (metadata dropped).
async fn upload(
    State(st): State<AppState>,
    CurrentUser(user): CurrentUser,
    multipart: Result<Multipart, MultipartRejection>,
) -> Result<(StatusCode, Json<Value>), ApiError> {
    require_partner(&user)?;
    let invalid = || ApiError::new(400, "INVALID_IMAGE");
    let mut multipart = multipart.map_err(|_| invalid())?;
    let mut raw: Option<Bytes> = None;
    while let Some(field) = multipart.next_field().await.map_err(|_| invalid())? {
        if field.name() == Some("file") {
            raw = Some(field.bytes().await.map_err(|_| invalid())?);
            break;
        }
    }
    let raw = raw.ok_or_else(invalid)?;
    if raw.len() > st.settings.max_photo_bytes {
        return Err(ApiError::new(413, "PAYLOAD_TOO_LARGE"));
    }
    let (count,): (i64,) = sqlx::query_as("SELECT count(*) FROM showcase_images WHERE partner_id = $1")
        .bind(&user.id)
        .fetch_one(&st.pool)
        .await?;
    if count >= MAX_IMAGES {
        return Err(ApiError::new(400, "TOO_MANY_IMAGES"));
    }
    let jpeg = tokio::task::spawn_blocking(move || images::process(&raw, &IMAGE))
        .await
        .map_err(|_| ApiError::internal())?
        .map_err(|_| invalid())?;
    let id = uuid::Uuid::new_v4().simple().to_string();
    let size = i32::try_from(jpeg.len()).unwrap_or(i32::MAX);
    st.storage.put(&image_key(&user.id, &id), jpeg, "image/jpeg").await?;
    sqlx::query("INSERT INTO showcase_images (id, partner_id, size_bytes, created_at) VALUES ($1, $2, $3, $4)")
        .bind(&id)
        .bind(&user.id)
        .bind(size)
        .bind(now())
        .execute(&st.pool)
        .await?;
    Ok((StatusCode::CREATED, Json(json!({ "id": id }))))
}

async fn image(State(st): State<AppState>, CurrentUser(user): CurrentUser, Path(image_id): Path<String>) -> Result<Response, ApiError> {
    require_partner(&user)?;
    let found: Option<(i32,)> = sqlx::query_as("SELECT size_bytes FROM showcase_images WHERE partner_id = $1 AND id = $2")
        .bind(&user.id)
        .bind(&image_id)
        .fetch_optional(&st.pool)
        .await?;
    found.ok_or_else(not_found)?;
    let bytes = st.storage.get(&image_key(&user.id, &image_id), None).await?.bytes().await.map_err(|_| ApiError::internal())?;
    let mut res = Response::new(Body::from(bytes));
    set_header(&mut res, header::CONTENT_TYPE, "image/jpeg");
    set_header(&mut res, header::CACHE_CONTROL, "private, max-age=31536000, immutable");
    Ok(res)
}
