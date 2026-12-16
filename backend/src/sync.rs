//! Sync engine — port of `backend/app/sync.py` (push/pull of offline-first records with optimistic versions).

use chrono::NaiveDate;
use serde_json::{json, Map, Value};
use sqlx::PgConnection;

use crate::db::now;
use crate::sanitize::{clean_text, MARKUP};

pub const MAX_BATCH: usize = 50;
pub const MAX_DATA_BYTES: usize = 8192;
pub const MAX_PULL_LIMIT: i64 = 500;
const NAME_MAX: usize = 100;

/// A mutation as sent by the client (already shape-checked by the route).
#[derive(Debug, Clone)]
pub struct Mutation {
    pub client_id: String,
    pub server_id: Option<String>,
    pub base_version: i64,
    pub op: String,
    pub data: Option<Map<String, Value>>,
}

#[derive(Debug, PartialEq, Eq)]
pub struct Invalid;

pub fn is_resource(name: &str) -> bool {
    matches!(name, "members" | "teams" | "events")
}

/// Python `^[^\x00-\x1f\x7f]{1,64}$` with `re.match`: `$` also matches before one trailing `\n`, so a single
/// trailing newline is tolerated (and kept in the stored id), exactly like the Python service.
fn valid_id(s: &str) -> bool {
    let body = s.strip_suffix('\n').unwrap_or(s);
    let n = body.chars().count();
    (1..=64).contains(&n) && body.chars().all(|c| (c as u32) >= 0x20 && c as u32 != 0x7f)
}

fn text(d: &Map<String, Value>, key: &str, required: bool, max_len: usize) -> Result<Option<String>, Invalid> {
    let s = match d.get(key) {
        None | Some(Value::Null) => return if required { Err(Invalid) } else { Ok(None) },
        Some(Value::String(s)) if s.is_empty() => return if required { Err(Invalid) } else { Ok(None) },
        Some(Value::String(s)) => s,
        Some(_) => return Err(Invalid),
    };
    if MARKUP.is_match(s) {
        return Err(Invalid);
    }
    let v = clean_text(s, false);
    if (required && v.is_empty()) || v.chars().count() > max_len {
        return Err(Invalid);
    }
    Ok(if v.is_empty() { None } else { Some(v) })
}

/// `YYYY-MM-DD`, a real calendar date (years 0001-9999).
fn date(d: &Map<String, Value>, key: &str) -> Result<String, Invalid> {
    let Some(Value::String(s)) = d.get(key) else { return Err(Invalid) };
    let b = s.as_bytes();
    if b.len() != 10 || b[4] != b'-' || b[7] != b'-' {
        return Err(Invalid);
    }
    let digits = |r: std::ops::Range<usize>| b[r].iter().all(u8::is_ascii_digit);
    if !(digits(0..4) && digits(5..7) && digits(8..10)) {
        return Err(Invalid);
    }
    let y: i32 = s[0..4].parse().map_err(|_| Invalid)?;
    let m: u32 = s[5..7].parse().map_err(|_| Invalid)?;
    let day: u32 = s[8..10].parse().map_err(|_| Invalid)?;
    if y < 1 {
        return Err(Invalid);
    }
    NaiveDate::from_ymd_opt(y, m, day).ok_or(Invalid)?;
    Ok(s.clone())
}

fn put(out: &mut Map<String, Value>, key: &str, v: Option<String>) {
    if let Some(v) = v {
        out.insert(key.to_string(), Value::String(v));
    }
}

/// Validates and normalises `data` for a resource; unknown keys are dropped. `None` (JSON null) is invalid.
pub fn validate(resource: &str, data: Option<&Map<String, Value>>) -> Result<Map<String, Value>, Invalid> {
    let d = data.ok_or(Invalid)?;
    let mut out = Map::new();
    match resource {
        "members" => {
            put(&mut out, "name", text(d, "name", true, NAME_MAX)?);
            put(&mut out, "role", text(d, "role", false, 200)?);
        }
        "teams" => put(&mut out, "name", text(d, "name", true, NAME_MAX)?),
        "events" => {
            put(&mut out, "title", text(d, "title", true, 200)?);
            put(&mut out, "date", Some(date(d, "date")?));
        }
        _ => return Err(Invalid),
    }
    // Python measures json.dumps(...) (ASCII-escaped); field limits above already keep us far below this.
    if serde_json::to_string(&out).map(|s| s.len()).unwrap_or(usize::MAX) > MAX_DATA_BYTES {
        return Err(Invalid);
    }
    Ok(out)
}

#[derive(Debug, sqlx::FromRow)]
struct Row {
    server_id: String,
    client_id: String,
    version: i32,
    deleted: bool,
    data: Value,
    seq: i64,
}

const COLS: &str = "server_id, client_id, version, deleted, data, seq";

fn record(r: &Row) -> Value {
    json!({
        "serverId": r.server_id,
        "clientId": r.client_id,
        "version": r.version,
        "deleted": r.deleted,
        "data": if r.data.is_object() { r.data.clone() } else { json!({}) },
    })
}

/// Serialises all writers (one global counter row), so `seq` is gap-free in commit order.
async fn lock_writers(conn: &mut PgConnection) -> Result<(), sqlx::Error> {
    sqlx::query_scalar::<_, i64>("SELECT value FROM sync_counter WHERE id = 1 FOR UPDATE").fetch_one(conn).await?;
    Ok(())
}

async fn next_seq(conn: &mut PgConnection) -> Result<i64, sqlx::Error> {
    sqlx::query_scalar::<_, i64>("UPDATE sync_counter SET value = value + 1 WHERE id = 1 RETURNING value")
        .fetch_one(conn)
        .await
}

async fn find(
    conn: &mut PgConnection,
    owner: &str,
    resource: &str,
    server_id: Option<&str>,
    client_id: &str,
) -> Result<Option<Row>, sqlx::Error> {
    let (col, key) = match server_id {
        Some(s) => ("server_id", s),
        None => ("client_id", client_id),
    };
    sqlx::query_as::<_, Row>(&format!("SELECT {COLS} FROM sync_records WHERE owner_id = $1 AND resource = $2 AND {col} = $3"))
        .bind(owner)
        .bind(resource)
        .bind(key)
        .fetch_optional(conn)
        .await
}

async fn insert(conn: &mut PgConnection, owner: &str, resource: &str, client_id: &str, data: Map<String, Value>) -> Result<Row, sqlx::Error> {
    let seq = next_seq(&mut *conn).await?;
    sqlx::query_as::<_, Row>(&format!(
        "INSERT INTO sync_records (server_id, owner_id, resource, client_id, version, deleted, data, seq, updated_at) \
         VALUES ($1, $2, $3, $4, 1, FALSE, $5, $6, $7) RETURNING {COLS}"
    ))
    .bind(uuid::Uuid::new_v4().to_string())
    .bind(owner)
    .bind(resource)
    .bind(client_id)
    .bind(Value::Object(data))
    .bind(seq)
    .bind(now())
    .fetch_one(conn)
    .await
}

async fn update(conn: &mut PgConnection, server_id: &str, data: Map<String, Value>) -> Result<Row, sqlx::Error> {
    let seq = next_seq(&mut *conn).await?;
    sqlx::query_as::<_, Row>(&format!(
        "UPDATE sync_records SET data = $1, version = version + 1, seq = $2, updated_at = $3 WHERE server_id = $4 RETURNING {COLS}"
    ))
    .bind(Value::Object(data))
    .bind(seq)
    .bind(now())
    .bind(server_id)
    .fetch_one(conn)
    .await
}

async fn tombstone(conn: &mut PgConnection, server_id: &str) -> Result<Row, sqlx::Error> {
    let seq = next_seq(&mut *conn).await?;
    sqlx::query_as::<_, Row>(&format!(
        "UPDATE sync_records SET data = '{{}}'::jsonb, deleted = TRUE, version = version + 1, seq = $1, updated_at = $2 \
         WHERE server_id = $3 RETURNING {COLS}"
    ))
    .bind(seq)
    .bind(now())
    .bind(server_id)
    .fetch_one(conn)
    .await
}

fn result(client_id: &str, status: &str, row: Option<&Row>) -> Value {
    let mut out = json!({"clientId": client_id, "status": status});
    if let Some(r) = row {
        out["record"] = record(r);
    }
    out
}

/// Applies one mutation inside the caller's transaction. Statuses: applied, conflict, gone, rejected.
pub async fn apply_mutation(conn: &mut PgConnection, owner: &str, resource: &str, m: &Mutation) -> Result<Value, sqlx::Error> {
    let cid = m.client_id.as_str();
    if !valid_id(cid) || !matches!(m.op.as_str(), "upsert" | "delete") {
        return Ok(result(cid, "rejected", None));
    }
    if m.server_id.as_deref().is_some_and(|s| !s.is_empty() && !valid_id(s)) {
        return Ok(result(cid, "rejected", None));
    }

    lock_writers(&mut *conn).await?;
    let server_id = m.server_id.as_deref().filter(|s| !s.is_empty());
    let base = m.base_version;
    let row = find(&mut *conn, owner, resource, server_id, cid).await?;
    let retry_of_create = server_id.is_none() && row.as_ref().is_some_and(|r| r.client_id == cid);

    if m.op == "delete" {
        let Some(row) = row else { return Ok(result(cid, "gone", None)) };
        if row.deleted {
            return Ok(result(cid, "applied", Some(&row)));
        }
        if base == i64::from(row.version) || retry_of_create {
            let t = tombstone(&mut *conn, &row.server_id).await?;
            return Ok(result(cid, "applied", Some(&t)));
        }
        return Ok(result(cid, "conflict", Some(&row)));
    }

    let Ok(data) = validate(resource, m.data.as_ref()) else { return Ok(result(cid, "rejected", None)) };

    let Some(row) = row else {
        if server_id.is_some() {
            return Ok(result(cid, "gone", None));
        }
        let r = insert(&mut *conn, owner, resource, cid, data).await?;
        return Ok(result(cid, "applied", Some(&r)));
    };
    if row.deleted {
        return Ok(result(cid, "gone", Some(&row)));
    }
    if row.data == Value::Object(data.clone()) {
        return Ok(result(cid, "applied", Some(&row)));
    }
    if base == i64::from(row.version) || retry_of_create {
        let r = update(&mut *conn, &row.server_id, data).await?;
        return Ok(result(cid, "applied", Some(&r)));
    }
    Ok(result(cid, "conflict", Some(&row)))
}

/// Records of `resource` changed after cursor `since`, oldest first.
pub async fn pull(conn: &mut PgConnection, owner: &str, resource: &str, since: Option<i64>, limit: i64) -> Result<Value, sqlx::Error> {
    let limit = limit.clamp(1, MAX_PULL_LIMIT);
    let start = since.unwrap_or(0);
    let mut rows = sqlx::query_as::<_, Row>(&format!(
        "SELECT {COLS} FROM sync_records WHERE owner_id = $1 AND resource = $2 AND seq > $3 ORDER BY seq LIMIT $4"
    ))
    .bind(owner)
    .bind(resource)
    .bind(start)
    .bind(limit + 1)
    .fetch_all(conn)
    .await?;
    let more = rows.len() as i64 > limit;
    rows.truncate(limit as usize);
    let cursor = rows.last().map(|r| r.seq).unwrap_or(start);
    Ok(json!({
        "records": rows.iter().map(record).collect::<Vec<_>>(),
        "cursor": cursor.to_string(),
        "hasMore": more,
    }))
}

/// Deletes tombstones older than `retention_days`; returns how many were removed.
pub async fn purge_tombstones(pool: &sqlx::PgPool, retention_days: i64) -> Result<u64, sqlx::Error> {
    let cutoff = now() - retention_days * 86400;
    let res = sqlx::query("DELETE FROM sync_records WHERE deleted IS TRUE AND updated_at < $1").bind(cutoff).execute(pool).await?;
    Ok(res.rows_affected())
}

#[cfg(test)]
mod tests {
    use super::*;

    fn obj(v: Value) -> Map<String, Value> {
        v.as_object().unwrap().clone()
    }

    #[test]
    fn ids() {
        assert!(valid_id("abc-123"));
        assert!(valid_id("abc\n")); // Python `$` quirk
        assert!(!valid_id(""));
        assert!(!valid_id("a\tb"));
        assert!(!valid_id("a\nb"));
        assert!(!valid_id(&"x".repeat(65)));
        assert!(valid_id(&"x".repeat(64)));
    }

    #[test]
    fn members_clean_and_drop_unknown() {
        let d = obj(json!({"name": "  Ana   Cruz ", "role": "", "extra": 1}));
        assert_eq!(validate("members", Some(&d)).unwrap(), obj(json!({"name": "Ana Cruz"})));
    }

    #[test]
    fn rejects_markup_missing_and_non_strings() {
        assert_eq!(validate("teams", Some(&obj(json!({"name": "<b>x"})))), Err(Invalid));
        assert_eq!(validate("teams", Some(&obj(json!({})))), Err(Invalid));
        assert_eq!(validate("teams", Some(&obj(json!({"name": 5})))), Err(Invalid));
        assert_eq!(validate("teams", None), Err(Invalid));
        assert_eq!(validate("teams", Some(&obj(json!({"name": "x".repeat(101)})))), Err(Invalid));
    }

    #[test]
    fn event_dates() {
        let ok = obj(json!({"title": "Meet", "date": "2026-02-28"}));
        assert!(validate("events", Some(&ok)).is_ok());
        for bad in ["2026-02-30", "2026-2-28", "20260228", "0000-01-01", "2026-13-01"] {
            assert_eq!(validate("events", Some(&obj(json!({"title": "t", "date": bad})))), Err(Invalid), "{bad}");
        }
    }

    #[test]
    fn resources() {
        assert!(is_resource("members") && is_resource("teams") && is_resource("events"));
        assert!(!is_resource("posts"));
    }
}
