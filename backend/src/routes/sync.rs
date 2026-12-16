//! `/v1/sync/*` — port of `backend/app/routers/sync.py`.

use std::collections::HashMap;

use axum::{
    body::Bytes,
    extract::{rejection::QueryRejection, Path, Query, State},
    routing::{get, post},
    Json, Router,
};
use serde_json::{json, Map, Value};

use crate::deps::{AppState, CurrentUser};
use crate::errors::{ApiError, Issue};
use crate::schemas::{lax_int, parse_json, Issues};
use crate::sync::{self as engine, Mutation};
use crate::validators::generic;

pub fn router() -> Router<AppState> {
    Router::new().route("/v1/sync/:resource/push", post(push)).route("/v1/sync/:resource", get(pull))
}

fn check(resource: &str) -> Result<(), ApiError> {
    if engine::is_resource(resource) {
        Ok(())
    } else {
        Err(ApiError::new(404, "UNKNOWN_RESOURCE"))
    }
}

/// Mirrors the Python `PushIn` / `Mutation` models, including the `fieldErrors` they produce.
fn parse_push(body: &Value) -> Result<Vec<Mutation>, ApiError> {
    let mut issues = Issues::default();
    let Some(obj) = body.as_object() else { return Err(ApiError::request_validation(vec![])) };
    let items = match obj.get("mutations") {
        None => {
            issues.push("mutations", "REQUIRED");
            None
        }
        Some(Value::Array(a)) => Some(a),
        Some(_) => {
            issues.push("mutations", "WRONG_TYPE");
            None
        }
    };
    let mut out = Vec::new();
    for (i, item) in items.into_iter().flatten().enumerate() {
        let Some(m) = item.as_object() else {
            issues.push(&i.to_string(), "WRONG_TYPE");
            continue;
        };
        let client_id = req_string(m, "clientId", &mut issues);
        let server_id = match m.get("serverId") {
            None | Some(Value::Null) => None,
            Some(Value::String(s)) => Some(s.clone()),
            Some(_) => {
                issues.push("serverId", "WRONG_TYPE");
                None
            }
        };
        let base_version = match m.get("baseVersion") {
            None => 0,
            Some(v) => lax_int(v).unwrap_or_else(|| {
                issues.push("baseVersion", "WRONG_TYPE");
                0
            }),
        };
        let op = req_string(m, "op", &mut issues);
        let data = match m.get("data") {
            None | Some(Value::Null) => None,
            Some(Value::Object(d)) => Some(d.clone()),
            Some(_) => {
                issues.push("data", "WRONG_TYPE");
                None
            }
        };
        if let (Some(client_id), Some(op)) = (client_id, op) {
            out.push(Mutation { client_id, server_id, base_version, op, data });
        }
    }
    if issues.list.is_empty() {
        Ok(out)
    } else {
        Err(ApiError::request_validation(issues.list))
    }
}

fn req_string(m: &Map<String, Value>, key: &str, issues: &mut Issues) -> Option<String> {
    match m.get(key) {
        None => {
            issues.push(key, "REQUIRED");
            None
        }
        Some(Value::String(s)) => Some(s.clone()),
        Some(_) => {
            issues.push(key, "WRONG_TYPE");
            None
        }
    }
}

async fn push(
    State(st): State<AppState>,
    CurrentUser(user): CurrentUser,
    Path(resource): Path<String>,
    body: Bytes,
) -> Result<Json<Value>, ApiError> {
    let mutations = parse_push(&parse_json(&body))?;
    check(&resource)?;
    if mutations.len() > engine::MAX_BATCH {
        return Err(ApiError::new(400, "TOO_MANY_MUTATIONS"));
    }
    // One transaction for the whole batch: an error rolls everything back (the guard rolls back on drop).
    let mut tx = st.pool.begin().await?;
    let mut results = Vec::with_capacity(mutations.len());
    for m in &mutations {
        results.push(engine::apply_mutation(&mut tx, &user.id, &resource, m).await?);
    }
    tx.commit().await?;
    Ok(Json(json!({ "results": results })))
}

async fn pull(
    State(st): State<AppState>,
    CurrentUser(user): CurrentUser,
    Path(resource): Path<String>,
    query: Result<Query<HashMap<String, String>>, QueryRejection>,
) -> Result<Json<Value>, ApiError> {
    let q = query.map(|Query(q)| q).unwrap_or_default();
    // `limit` (default 200, >= 1) is validated before the resource, like FastAPI's parameter validation.
    let limit = match q.get("limit") {
        None => 200,
        Some(s) => match s.trim().parse::<i64>() {
            Ok(n) if n >= 1 => n,
            _ => {
                return Err(ApiError::request_validation(vec![Issue {
                    field: "limit".into(),
                    code: "WRONG_TYPE".into(),
                    message: generic("WRONG_TYPE", "limit"),
                }]))
            }
        },
    };
    check(&resource)?;
    let mut cursor = None;
    if let Some(since) = q.get("since").filter(|s| !s.is_empty()) {
        if !since.bytes().all(|b| b.is_ascii_digit()) || since.len() > 18 {
            return Err(ApiError::new(400, "BAD_CURSOR"));
        }
        cursor = since.parse::<i64>().ok();
    }
    let mut conn = st.pool.acquire().await?;
    Ok(Json(engine::pull(&mut conn, &user.id, &resource, cursor, limit).await?))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_valid_push() {
        let v = json!({"mutations": [{"clientId": "a", "op": "upsert", "baseVersion": "2", "data": {"name": "x"}, "junk": 1}]});
        let m = parse_push(&v).unwrap();
        assert_eq!((m[0].base_version, m[0].op.as_str(), m[0].server_id.is_none()), (2, "upsert", true));
    }

    #[test]
    fn reports_shape_errors() {
        let e = parse_push(&json!({})).unwrap_err();
        assert_eq!(e.fields[0].code, "REQUIRED");
        let e = parse_push(&json!({"mutations": [1, {"op": 5, "data": []}]})).unwrap_err();
        let got: Vec<_> = e.fields.iter().map(|i| (i.field.as_str(), i.code.as_str())).collect();
        assert_eq!(got, vec![("0", "WRONG_TYPE"), ("clientId", "REQUIRED"), ("op", "WRONG_TYPE"), ("data", "WRONG_TYPE")]);
        assert!(parse_push(&json!([])).is_err());
    }
}
