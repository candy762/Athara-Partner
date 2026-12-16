//! Partner posts — port of `backend/app/posts.py`: a caption plus up to `MAX_POST_MEDIA` images/videos.
//!
//! Images are re-encoded to JPEG (EXIF and metadata dropped, longest side 2048 px). Videos are stored as uploaded after
//! their container type is checked by content (MP4/MOV/WebM): the client-declared type and file name are never trusted.
//! Objects are stored in MinIO as `<partner id>/posts/<post id>/<media id>.<ext>`, so deleting an account (which removes
//! the `<id>/` prefix) removes its post files too. Uploads are spooled to a temporary folder first.

use std::collections::HashMap;
use std::io::Cursor;
use std::path::{Path, PathBuf};

use axum::extract::multipart::{Field, Multipart, MultipartError};
use axum::http::StatusCode;
use image::codecs::jpeg::JpegEncoder;
use image::{ExtendedColorType, ImageEncoder, RgbImage};
use serde_json::{json, Map, Value};
use sqlx::{PgConnection, PgPool};
use tokio::io::{AsyncReadExt, AsyncWriteExt};

use crate::partner::require_partner;
use crate::config::Settings;
use crate::db::now;
use crate::deps::AppState;
use crate::errors::ApiError;
use crate::images::{self, Kind};
use crate::models::User;
use crate::storage::Storage;
use crate::validators::{self as v, bad};

pub const CAPTION_MAX: usize = 2200;
/// Longest caption text we are willing to buffer before rejecting it as too long.
const CAPTION_READ_CAP: usize = 64 * 1024;
/// Longest place name / location text, and how many places one post can list.
pub const LOCATION_MAX: usize = 120;
pub const PLACES_MAX: usize = 10;
const POST_IMAGE: Kind = Kind { name: "post", column: None, max_side: 2048, png: false };

fn new_id() -> String {
    uuid::Uuid::new_v4().simple().to_string()
}

fn io_error(e: std::io::Error) -> ApiError {
    tracing::error!("post media i/o error: {e}");
    ApiError::internal()
}

fn multipart_error(e: MultipartError) -> ApiError {
    if e.status() == StatusCode::PAYLOAD_TOO_LARGE {
        ApiError::new(413, "PAYLOAD_TOO_LARGE")
    } else {
        ApiError::request_validation(vec![])
    }
}

fn post_prefix(partner_id: &str, post_id: &str) -> String {
    format!("{partner_id}/posts/{post_id}/")
}

/// File extension for a stored mime type (`None` for anything we never store).
fn ext_of(mime: &str) -> Option<&'static str> {
    match mime {
        "image/jpeg" => Some("jpg"),
        "video/mp4" => Some("mp4"),
        "video/quicktime" => Some("mov"),
        "video/webm" => Some("webm"),
        _ => None,
    }
}

pub fn media_key(partner_id: &str, post_id: &str, media_id: &str, mime: &str) -> Option<String> {
    let ext = ext_of(mime)?;
    Some(format!("{}{media_id}.{ext}", post_prefix(partner_id, post_id)))
}

/// Container type of a video by its first bytes: `(extension, mime)`.
fn sniff_video(head: &[u8]) -> Option<(&'static str, &'static str)> {
    if head.len() >= 12 && &head[4..8] == b"ftyp" {
        return Some(if &head[8..12] == b"qt  " { ("mov", "video/quicktime") } else { ("mp4", "video/mp4") });
    }
    if head.len() >= 4 && head[..4] == [0x1A, 0x45, 0xDF, 0xA3] {
        return Some(("webm", "video/webm"));
    }
    None
}

// ---------------------------------------------------------------------------------------------------------------------
// JSON shape

struct PostRow {
    id: String,
    caption: Option<String>,
    created_at: i64,
    place: PostPlaces,
}

/// Where a post happened: the main location text and coordinates, plus every place the partner picked (main first).
#[derive(Clone, Debug, Default, PartialEq)]
pub struct PostPlaces {
    pub location: Option<String>,
    pub latitude: Option<f64>,
    pub longitude: Option<f64>,
    pub places: Vec<Value>,
}

impl PostPlaces {
    /// From a database row: the stored `places` column is a JSON array (anything else counts as empty).
    fn from_row(location: Option<String>, latitude: Option<f64>, longitude: Option<f64>, places: Value) -> Self {
        let places = match places {
            Value::Array(items) => items,
            _ => Vec::new(),
        };
        PostPlaces { location, latitude, longitude, places }
    }

    /// Validates what the app sent. `places` is a JSON array of `{name, latitude, longitude}` (at most `PLACES_MAX`);
    /// the first one becomes the main location. Without places, `location` is a plain text location with no coordinates.
    pub fn parse(location_raw: Option<&str>, places_raw: Option<&Value>) -> Result<Self, ApiError> {
        let places: Vec<Value> = match places_raw {
            None | Some(Value::Null) => Vec::new(),
            Some(Value::Array(items)) => {
                if items.len() > PLACES_MAX {
                    return Err(bad("places", "TOO_LONG").into());
                }
                let mut out = Vec::with_capacity(items.len());
                for item in items {
                    let name = item.get("name").and_then(Value::as_str);
                    let name = v::short(name, "places", LOCATION_MAX, false)?.ok_or_else(|| bad("places", "INVALID"))?;
                    let lat = item.get("latitude").and_then(Value::as_f64).filter(|n| n.is_finite() && (-90.0..=90.0).contains(n));
                    let lng = item.get("longitude").and_then(Value::as_f64).filter(|n| n.is_finite() && (-180.0..=180.0).contains(n));
                    let (Some(lat), Some(lng)) = (lat, lng) else { return Err(bad("places", "INVALID").into()) };
                    out.push(json!({"name": name, "latitude": lat, "longitude": lng}));
                }
                out
            }
            Some(_) => return Err(bad("places", "WRONG_TYPE").into()),
        };
        if let Some(main) = places.first() {
            return Ok(PostPlaces {
                location: main.get("name").and_then(Value::as_str).map(str::to_owned),
                latitude: main.get("latitude").and_then(Value::as_f64),
                longitude: main.get("longitude").and_then(Value::as_f64),
                places,
            });
        }
        let location = v::short(location_raw, "location", LOCATION_MAX, false)?;
        Ok(PostPlaces { location, latitude: None, longitude: None, places })
    }
}

struct MediaItem {
    id: String,
    kind: String,
}

struct Author {
    id: String,
    name: String,
    location: Option<String>,
    logo_url: Option<String>,
}

/// `keep_nulls` mirrors the Python response models: the feed sends explicit nulls, the other endpoints leave them out.
fn post_json(s: &Settings, post: &PostRow, media: &[MediaItem], author: Option<&Author>, keep_nulls: bool) -> Value {
    let mut out = Map::new();
    out.insert("id".into(), json!(post.id));
    match &post.caption {
        Some(c) => {
            out.insert("caption".into(), json!(c));
        }
        None if keep_nulls => {
            out.insert("caption".into(), Value::Null);
        }
        None => {}
    }
    out.insert("createdAt".into(), json!(post.created_at));
    let place = &post.place;
    match &place.location {
        Some(l) => {
            out.insert("location".into(), json!(l));
        }
        None if keep_nulls => {
            out.insert("location".into(), Value::Null);
        }
        None => {}
    }
    if let (Some(lat), Some(lng)) = (place.latitude, place.longitude) {
        out.insert("latitude".into(), json!(lat));
        out.insert("longitude".into(), json!(lng));
    } else if keep_nulls {
        out.insert("latitude".into(), Value::Null);
        out.insert("longitude".into(), Value::Null);
    }
    if !place.places.is_empty() || keep_nulls {
        out.insert("places".into(), Value::Array(place.places.clone()));
    }
    let media: Vec<Value> = media
        .iter()
        .map(|m| json!({"id": m.id, "kind": m.kind, "url": format!("{}/v1/posts/{}/media/{}", s.public_base_url, post.id, m.id)}))
        .collect();
    out.insert("media".into(), Value::Array(media));
    if let Some(a) = author {
        // The place picked for this post wins over the partner's profile location.
        let location = place.location.clone().or_else(|| a.location.clone());
        out.insert("author".into(), json!({"id": a.id, "name": a.name, "location": location, "logoUrl": a.logo_url}));
    }
    Value::Object(out)
}

async fn media_for(conn: &mut PgConnection, post_ids: &[String]) -> Result<HashMap<String, Vec<MediaItem>>, sqlx::Error> {
    let mut by_post: HashMap<String, Vec<MediaItem>> = post_ids.iter().map(|id| (id.clone(), Vec::new())).collect();
    if post_ids.is_empty() {
        return Ok(by_post);
    }
    let rows: Vec<(String, String, String)> =
        sqlx::query_as("SELECT post_id, id, kind FROM post_media WHERE post_id = ANY($1) ORDER BY post_id, position")
            .bind(post_ids)
            .fetch_all(conn)
            .await?;
    for (post_id, id, kind) in rows {
        by_post.entry(post_id).or_default().push(MediaItem { id, kind });
    }
    Ok(by_post)
}

// ---------------------------------------------------------------------------------------------------------------------
// Reading

/// The partner's own newest posts.
pub async fn recent(pool: &PgPool, user: &User, s: &Settings, limit: i64) -> Result<Value, ApiError> {
    require_partner(user)?;
    let mut conn = pool.acquire().await?;
    let rows: Vec<(String, Option<String>, i64, Option<String>, Option<f64>, Option<f64>, Value)> = sqlx::query_as(
        "SELECT id, caption, created_at, location, latitude, longitude, places FROM posts WHERE partner_id = $1 ORDER BY created_at DESC, id DESC LIMIT $2",
    )
    .bind(&user.id)
    .bind(limit)
    .fetch_all(&mut *conn)
    .await?;
    let ids: Vec<String> = rows.iter().map(|r| r.0.clone()).collect();
    let mut media = media_for(&mut conn, &ids).await?;
    let posts: Vec<Value> = rows
        .into_iter()
        .map(|(id, caption, created_at, location, latitude, longitude, places)| {
            let items = media.remove(&id).unwrap_or_default();
            let place = PostPlaces::from_row(location, latitude, longitude, places);
            post_json(s, &PostRow { id, caption, created_at, place }, &items, None, false)
        })
        .collect();
    Ok(json!({ "posts": posts }))
}

/// `<created_at>-<post id>`; the id is alphanumeric, so the first `-` splits it unambiguously.
fn parse_cursor(value: Option<&str>) -> Result<Option<(i64, String)>, ApiError> {
    let invalid = || ApiError::new(400, "INVALID_CURSOR");
    let Some(value) = value.filter(|v| !v.is_empty()) else { return Ok(None) };
    let (created, post_id) = value.split_once('-').ok_or_else(invalid)?;
    if created.is_empty()
        || created.len() > 12
        || !created.bytes().all(|b| b.is_ascii_digit())
        || post_id.is_empty()
        || !post_id.chars().all(char::is_alphanumeric)
    {
        return Err(invalid());
    }
    Ok(Some((created.parse().map_err(|_| invalid())?, post_id.to_string())))
}

/// Replaces the caption of one of the partner's own posts (`None` clears it). A post must keep a caption or media.
/// `place` is `Some` only when the request carried a location: it then replaces the post's location and places
/// (an empty one clears them); `None` leaves them as they are.
pub async fn update_caption(
    pool: &PgPool,
    user: &User,
    s: &Settings,
    post_id: &str,
    caption_raw: Option<&str>,
    place: Option<PostPlaces>,
) -> Result<Value, ApiError> {
    require_partner(user)?;
    let caption = v::short(caption_raw, "caption", CAPTION_MAX, true)?;
    let mut conn = pool.acquire().await?;
    let row: Option<(i64, Option<String>, Option<f64>, Option<f64>, Value)> =
        sqlx::query_as("SELECT created_at, location, latitude, longitude, places FROM posts WHERE id = $1 AND partner_id = $2")
            .bind(post_id)
            .bind(&user.id)
            .fetch_optional(&mut *conn)
            .await?;
    // Someone else's post looks the same as a missing one.
    let Some((created_at, location, latitude, longitude, places)) = row else { return Err(ApiError::new(404, "NOT_FOUND")) };
    let place = place.unwrap_or_else(|| PostPlaces::from_row(location, latitude, longitude, places));
    let mut media = media_for(&mut conn, &[post_id.to_string()]).await?;
    let items = media.remove(post_id).unwrap_or_default();
    if caption.is_none() && items.is_empty() {
        return Err(ApiError::new(400, "EMPTY_POST"));
    }
    sqlx::query("UPDATE posts SET caption = $1, location = $2, latitude = $3, longitude = $4, places = $5 WHERE id = $6 AND partner_id = $7")
        .bind(&caption)
        .bind(&place.location)
        .bind(place.latitude)
        .bind(place.longitude)
        .bind(Value::Array(place.places.clone()))
        .bind(post_id)
        .bind(&user.id)
        .execute(&mut *conn)
        .await?;
    Ok(post_json(s, &PostRow { id: post_id.to_string(), caption, created_at, place }, &items, None, false))
}

/// Newest posts from every partner, for the personal app. Keyset-paginated by `(created_at, id)`.
pub async fn feed(pool: &PgPool, s: &Settings, limit: i64, before: Option<&str>) -> Result<Value, ApiError> {
    let cursor = parse_cursor(before)?;
    let mut conn = pool.acquire().await?;
    const HEAD: &str = "SELECT p.id, p.caption, p.created_at, u.id, u.display_name, u.location, u.logo_etag, p.location, p.latitude, p.longitude, p.places FROM posts p JOIN users u ON u.id = p.partner_id";
    const TAIL: &str = "ORDER BY p.created_at DESC, p.id DESC";
    type Row = (String, Option<String>, i64, String, String, Option<String>, Option<String>, Option<String>, Option<f64>, Option<f64>, Value);
    let mut rows: Vec<Row> = match &cursor {
        Some((created, id)) => {
            sqlx::query_as(&format!("{HEAD} WHERE p.created_at < $1 OR (p.created_at = $1 AND p.id < $2) {TAIL} LIMIT $3"))
                .bind(created)
                .bind(id)
                .bind(limit + 1)
                .fetch_all(&mut *conn)
                .await?
        }
        None => sqlx::query_as(&format!("{HEAD} {TAIL} LIMIT $1")).bind(limit + 1).fetch_all(&mut *conn).await?,
    };
    let more = rows.len() as i64 > limit;
    rows.truncate(limit as usize);
    let ids: Vec<String> = rows.iter().map(|r| r.0.clone()).collect();
    let mut media = media_for(&mut conn, &ids).await?;
    let next_cursor = if more { rows.last().map(|r| format!("{}-{}", r.2, r.0)) } else { None };
    let posts: Vec<Value> = rows
        .into_iter()
        .map(|(id, caption, created_at, author_id, name, location, logo_etag, post_location, latitude, longitude, places)| {
            let items = media.remove(&id).unwrap_or_default();
            let logo_url = crate::users::partner_logo_url(s, &author_id, logo_etag.as_deref());
            let place = PostPlaces::from_row(post_location, latitude, longitude, places);
            post_json(s, &PostRow { id, caption, created_at, place }, &items, Some(&Author { id: author_id, name, location, logo_url }), true)
        })
        .collect();
    Ok(json!({"posts": posts, "nextCursor": next_cursor}))
}

/// `(partner id, mime)` of a media file, if the post/media pair exists.
pub async fn find_media(pool: &PgPool, post_id: &str, media_id: &str) -> Result<Option<(String, String)>, sqlx::Error> {
    sqlx::query_as(
        "SELECT p.partner_id, m.mime FROM posts p JOIN post_media m ON m.post_id = p.id WHERE p.id = $1 AND m.id = $2",
    )
    .bind(post_id)
    .bind(media_id)
    .fetch_optional(pool)
    .await
}

// ---------------------------------------------------------------------------------------------------------------------
// Creating

/// An upload that has been copied to disk but not yet validated.
struct Spooled {
    id: String,
    path: PathBuf,
    size: usize,
}

/// A media file that is stored in MinIO.
struct Stored {
    id: String,
    kind: &'static str,
    mime: &'static str,
    size: usize,
}

/// Copies one multipart file part to disk in chunks, refusing anything over `limit` bytes.
async fn spool(field: &mut Field<'_>, dest: &Path, limit: usize) -> Result<usize, ApiError> {
    let mut out = tokio::fs::File::create(dest).await.map_err(io_error)?;
    let mut size = 0usize;
    while let Some(chunk) = field.chunk().await.map_err(multipart_error)? {
        size += chunk.len();
        if size > limit {
            return Err(ApiError::new(413, "PAYLOAD_TOO_LARGE"));
        }
        out.write_all(&chunk).await.map_err(io_error)?;
    }
    out.flush().await.map_err(io_error)?;
    Ok(size)
}

async fn read_caption(field: &mut Field<'_>) -> Result<String, ApiError> {
    let mut buf: Vec<u8> = Vec::new();
    while let Some(chunk) = field.chunk().await.map_err(multipart_error)? {
        buf.extend_from_slice(&chunk);
        if buf.len() > CAPTION_READ_CAP {
            return Err(bad("caption", "TOO_LONG").into());
        }
    }
    Ok(String::from_utf8_lossy(&buf).into_owned())
}

/// Validates one spooled upload and stores the final object under `prefix`.
async fn finalize(p: &Spooled, prefix: &str, st: &AppState) -> Result<Stored, ApiError> {
    let mut head = Vec::with_capacity(16);
    tokio::fs::File::open(&p.path).await.map_err(io_error)?.take(16).read_to_end(&mut head).await.map_err(io_error)?;
    if let Some((ext, mime)) = sniff_video(&head) {
        st.storage.put_file(&format!("{prefix}{}.{ext}", p.id), &p.path, p.size as u64, mime).await?;
        return Ok(Stored { id: p.id.clone(), kind: "VIDEO", mime, size: p.size });
    }
    if p.size > st.settings.max_photo_bytes {
        return Err(ApiError::new(413, "PAYLOAD_TOO_LARGE"));
    }
    let raw = tokio::fs::read(&p.path).await.map_err(io_error)?;
    let jpeg = tokio::task::spawn_blocking(move || images::process(&raw, &POST_IMAGE))
        .await
        .map_err(|_| ApiError::internal())?
        .map_err(|_| ApiError::new(400, "INVALID_MEDIA"))?;
    let size = jpeg.len();
    st.storage.put(&format!("{prefix}{}.jpg", p.id), jpeg, "image/jpeg").await?;
    Ok(Stored { id: p.id.clone(), kind: "IMAGE", mime: "image/jpeg", size })
}

async fn insert_post(
    pool: &PgPool,
    partner_id: &str,
    post_id: &str,
    caption: Option<&str>,
    place: &PostPlaces,
    media: &[Stored],
) -> Result<i64, sqlx::Error> {
    let created_at = now();
    let mut tx = pool.begin().await?;
    sqlx::query("INSERT INTO posts (id, partner_id, caption, created_at, location, latitude, longitude, places) VALUES ($1, $2, $3, $4, $5, $6, $7, $8)")
        .bind(post_id)
        .bind(partner_id)
        .bind(caption)
        .bind(created_at)
        .bind(&place.location)
        .bind(place.latitude)
        .bind(place.longitude)
        .bind(Value::Array(place.places.clone()))
        .execute(&mut *tx)
        .await?;
    for (i, m) in media.iter().enumerate() {
        sqlx::query("INSERT INTO post_media (id, post_id, position, kind, mime, size_bytes) VALUES ($1, $2, $3, $4, $5, $6)")
            .bind(&m.id)
            .bind(post_id)
            .bind(i as i32)
            .bind(m.kind)
            .bind(m.mime)
            .bind(i32::try_from(m.size).unwrap_or(i32::MAX))
            .execute(&mut *tx)
            .await?;
    }
    tx.commit().await?;
    Ok(created_at)
}

/// multipart/form-data: optional `caption`, optional `places` (JSON array of `{name, latitude, longitude}`, first = main) or a
/// plain `location` text, plus up to `MAX_POST_MEDIA` `media` files (images or videos, in order).
/// `multipart` is `None` when the request was not multipart at all (treated like an empty form).
pub async fn create_post(st: &AppState, user: &User, multipart: Option<Multipart>) -> Result<Value, ApiError> {
    require_partner(user)?;
    let s = &*st.settings;
    let post_id = new_id();
    let folder = std::env::temp_dir().join(format!("athara-post-{post_id}"));
    let result = build(st, user, &post_id, &folder, multipart).await;
    let _ = tokio::fs::remove_dir_all(&folder).await;
    if result.is_err() {
        let _ = st.storage.delete_prefix(&post_prefix(&user.id, &post_id)).await;
    }
    result
}

async fn build(st: &AppState, user: &User, post_id: &str, folder: &Path, multipart: Option<Multipart>) -> Result<Value, ApiError> {
    let s = &*st.settings;
    let mut caption_raw: Option<String> = None;
    let mut location_raw: Option<String> = None;
    let mut places_raw: Option<String> = None;
    let mut parts: Vec<Spooled> = Vec::new();
    let mut too_many = false;
    let mut remaining = s.max_post_request_bytes;

    if let Some(mut mp) = multipart {
        while let Some(mut field) = mp.next_field().await.map_err(multipart_error)? {
            let name = field.name().map(str::to_owned);
            match name.as_deref() {
                Some("caption") => caption_raw = Some(read_caption(&mut field).await?),
                // Small text fields: the same size cap as a caption keeps a hostile client from buffering more.
                Some("location") => location_raw = Some(read_caption(&mut field).await?),
                Some("places") => places_raw = Some(read_caption(&mut field).await?),
                Some("media") => {
                    if parts.len() >= s.max_post_media {
                        too_many = true;
                        break;
                    }
                    tokio::fs::create_dir_all(folder).await.map_err(io_error)?;
                    let id = new_id();
                    let path = folder.join(format!("{id}.part"));
                    let size = spool(&mut field, &path, s.max_post_video_bytes.min(remaining)).await?;
                    remaining -= size;
                    parts.push(Spooled { id, path, size });
                }
                _ => {}
            }
        }
    }

    let caption = v::short(caption_raw.as_deref(), "caption", CAPTION_MAX, true)?;
    if parts.is_empty() && caption.is_none() {
        return Err(ApiError::new(400, "EMPTY_POST"));
    }
    if too_many {
        return Err(ApiError::new(400, "TOO_MANY_MEDIA"));
    }
    let places_json = match places_raw.as_deref().map(str::trim).filter(|t| !t.is_empty()) {
        Some(text) => Some(serde_json::from_str::<Value>(text).map_err(|_| bad("places", "WRONG_TYPE"))?),
        None => None,
    };
    let place = PostPlaces::parse(location_raw.as_deref(), places_json.as_ref())?;

    let mut stored = Vec::with_capacity(parts.len());
    for p in &parts {
        stored.push(finalize(p, &post_prefix(&user.id, post_id), st).await?);
    }
    let created_at = insert_post(&st.pool, &user.id, post_id, caption.as_deref(), &place, &stored).await?;

    let items: Vec<MediaItem> = stored.iter().map(|m| MediaItem { id: m.id.clone(), kind: m.kind.to_string() }).collect();
    Ok(post_json(s, &PostRow { id: post_id.to_string(), caption, created_at, place }, &items, None, false))
}

// ---------------------------------------------------------------------------------------------------------------------
// Development seed data

/// A 1200x750 vertical gradient, JPEG quality 85.
fn sample_jpeg() -> Vec<u8> {
    let (w, h) = (1200u32, 750u32);
    let img = RgbImage::from_fn(w, h, |_, y| {
        let i = y * 255 / (h - 1);
        image::Rgb([(30 + i * 60 / 255) as u8, (110 + i * 70 / 255) as u8, (120 + i * 50 / 255) as u8])
    });
    let mut out = Cursor::new(Vec::new());
    JpegEncoder::new_with_quality(&mut out, 85)
        .write_image(img.as_raw(), w, h, ExtendedColorType::Rgb8)
        .expect("encoding an in-memory gradient cannot fail");
    out.into_inner()
}

/// One sample post with a generated cover image.
pub async fn add_sample(pool: &PgPool, user: &User, storage: &Storage) -> Result<(), ApiError> {
    require_partner(user)?;
    let post_id = new_id();
    let jpeg = sample_jpeg();
    let media = Stored { id: new_id(), kind: "IMAGE", mime: "image/jpeg", size: jpeg.len() };
    let result = async {
        let key = format!("{}{}.jpg", post_prefix(&user.id, &post_id), media.id);
        storage.put(&key, jpeg, "image/jpeg").await?;
        insert_post(pool, &user.id, &post_id, Some("Fresh from the kitchen today. Come say hi!"), &PostPlaces::default(), std::slice::from_ref(&media)).await?;
        Ok::<(), ApiError>(())
    }
    .await;
    if result.is_err() {
        let _ = storage.delete_prefix(&post_prefix(&user.id, &post_id)).await;
    }
    result
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn video_containers_are_sniffed_by_content() {
        assert_eq!(sniff_video(b"\0\0\0\x18ftypmp42\0\0\0\0"), Some(("mp4", "video/mp4")));
        assert_eq!(sniff_video(b"\0\0\0\x14ftypqt  \0\0\0\0"), Some(("mov", "video/quicktime")));
        assert_eq!(sniff_video(&[0x1A, 0x45, 0xDF, 0xA3, 1, 2, 3]), Some(("webm", "video/webm")));
        assert_eq!(sniff_video(b"\xFF\xD8\xFF\xE0jpegdata....."), None);
        assert_eq!(sniff_video(b"short"), None);
    }

    #[test]
    fn media_keys_follow_the_documented_layout() {
        let key = media_key("partner", "post", "m1", "video/mp4").unwrap();
        assert_eq!(key, "partner/posts/post/m1.mp4");
        assert!(media_key("partner", "post", "m1", "text/html").is_none());
    }

    #[test]
    fn cursors() {
        assert_eq!(parse_cursor(None).unwrap(), None);
        assert_eq!(parse_cursor(Some("")).unwrap(), None);
        assert_eq!(parse_cursor(Some("1700000000-abc123")).unwrap(), Some((1_700_000_000, "abc123".to_string())));
        for bad in ["nonsense", "-abc", "123-", "12a-abc", "1234567890123-abc", "1-a-b", "1-a b"] {
            assert_eq!(parse_cursor(Some(bad)).unwrap_err().code, "INVALID_CURSOR", "{bad}");
        }
    }

    #[test]
    fn post_json_nulls() {
        let s = Settings::for_tests();
        let post = PostRow { id: "p1".into(), caption: None, created_at: 5, place: PostPlaces::default() };
        let media = [MediaItem { id: "m1".into(), kind: "IMAGE".into() }];
        let quiet = post_json(&s, &post, &media, None, false);
        assert!(quiet.get("caption").is_none() && quiet.get("author").is_none());
        assert!(quiet.get("location").is_none() && quiet.get("latitude").is_none() && quiet.get("places").is_none());
        assert_eq!(quiet["media"][0]["url"], "http://localhost:8080/v1/posts/p1/media/m1");
        let author = Author { id: "b".into(), name: "Cafe".into(), location: None, logo_url: None };
        let loud = post_json(&s, &post, &media, Some(&author), true);
        assert_eq!(loud["caption"], Value::Null);
        assert_eq!(loud["author"], json!({"id": "b", "name": "Cafe", "location": null, "logoUrl": null}));
        assert_eq!((loud["location"].clone(), loud["latitude"].clone(), loud["places"].clone()), (Value::Null, Value::Null, json!([])));
    }

    #[test]
    fn places_first_is_the_main_location() {
        let raw = json!([
            {"name": "Cebu City, Cebu, Philippines", "latitude": 10.3157, "longitude": 123.8854},
            {"name": "Bohol, Philippines", "latitude": 9.85, "longitude": 124.14},
        ]);
        let p = PostPlaces::parse(Some("ignored"), Some(&raw)).unwrap();
        assert_eq!(p.location.as_deref(), Some("Cebu City, Cebu, Philippines"));
        assert_eq!((p.latitude, p.longitude), (Some(10.3157), Some(123.8854)));
        assert_eq!(p.places.len(), 2);
        // Without places the text location stands alone, with no coordinates.
        let text = PostPlaces::parse(Some("  Cebu  "), None).unwrap();
        assert_eq!((text.location.as_deref(), text.latitude, text.places.len()), (Some("Cebu"), None, 0));
        // The post JSON carries the author's location from the post's main place.
        let s = Settings::for_tests();
        let author = Author { id: "b".into(), name: "Cafe".into(), location: Some("Home".into()), logo_url: None };
        let post = PostRow { id: "p1".into(), caption: None, created_at: 5, place: p };
        let out = post_json(&s, &post, &[], Some(&author), true);
        assert_eq!(out["author"]["location"], "Cebu City, Cebu, Philippines");
        assert_eq!(out["places"][1]["name"], "Bohol, Philippines");
    }

    #[test]
    fn bad_places_are_rejected() {
        for bad_places in [
            json!("nope"),
            json!([{"name": "X", "latitude": 91.0, "longitude": 0.0}]),
            json!([{"name": "X", "latitude": 0.0, "longitude": 181.0}]),
            json!([{"name": "", "latitude": 0.0, "longitude": 0.0}]),
            json!([{"latitude": 0.0, "longitude": 0.0}]),
            Value::Array((0..=PLACES_MAX).map(|i| json!({"name": format!("P{i}"), "latitude": 0.0, "longitude": 0.0})).collect()),
        ] {
            assert!(PostPlaces::parse(None, Some(&bad_places)).is_err(), "{bad_places}");
        }
    }

    #[test]
    fn sample_image_is_a_jpeg_of_the_expected_size() {
        let bytes = sample_jpeg();
        assert_eq!(&bytes[..2], &[0xFF, 0xD8]);
        let img = image::load_from_memory(&bytes).unwrap();
        assert_eq!((img.width(), img.height()), (1200, 750));
    }
}
