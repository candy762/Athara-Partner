use axum::{
    http::{HeaderName, HeaderValue, StatusCode},
    response::{IntoResponse, Response},
    Json,
};
use serde::Serialize;
use serde_json::{json, Map, Value};

/// One field-level validation problem (`fieldErrors` entry).
#[derive(Debug, Clone, Serialize)]
pub struct Issue {
    pub field: String,
    pub code: String,
    pub message: String,
}

/// Error type of every handler. Serialises to `{"code": ..., "message"?, "existingType"?, "fieldErrors"?}`.
#[derive(Debug)]
pub struct ApiError {
    pub status: u16,
    pub code: String,
    pub message: Option<String>,
    pub existing_type: Option<String>,
    pub headers: Vec<(&'static str, String)>,
    pub fields: Vec<Issue>,
    force_fields: bool,
}

impl ApiError {
    pub fn new(status: u16, code: &str) -> Self {
        Self {
            status,
            code: code.to_string(),
            message: None,
            existing_type: None,
            headers: vec![],
            fields: vec![],
            force_fields: false,
        }
    }

    pub fn internal() -> Self {
        Self::new(500, "INTERNAL")
    }

    pub fn message(mut self, m: &str) -> Self {
        self.message = Some(m.to_string());
        self
    }

    pub fn existing_type(mut self, t: &str) -> Self {
        self.existing_type = Some(t.to_string());
        self
    }

    pub fn header(mut self, k: &'static str, v: String) -> Self {
        self.headers.push((k, v));
        self
    }

    /// Errors collected by a validators `Collector`: names keep first-seen order.
    pub fn collected(issues: Vec<Issue>) -> Self {
        let mut names: Vec<&str> = vec![];
        for i in &issues {
            if !names.contains(&i.field.as_str()) {
                names.push(&i.field);
            }
        }
        let message = format!("Invalid: {}", names.join(", "));
        let mut e = Self::new(400, "INVALID_REQUEST").message(&message);
        e.fields = issues;
        e
    }

    /// Request-shape errors (the equivalent of FastAPI's RequestValidationError handler): names sorted,
    /// `fieldErrors` is always present, even when empty.
    pub fn request_validation(issues: Vec<Issue>) -> Self {
        let mut names: Vec<&str> = issues.iter().map(|i| i.field.as_str()).collect();
        names.sort_unstable();
        names.dedup();
        let message = format!("Invalid: {}", names.join(", "));
        let mut e = Self::new(400, "INVALID_REQUEST").message(&message);
        e.fields = issues;
        e.force_fields = true;
        e
    }

    pub fn body(&self) -> Value {
        let mut out = Map::new();
        out.insert("code".into(), json!(self.code));
        if let Some(m) = &self.message {
            if !m.is_empty() {
                out.insert("message".into(), json!(m));
            }
        }
        if let Some(t) = &self.existing_type {
            out.insert("existingType".into(), json!(t));
        }
        if !self.fields.is_empty() || self.force_fields {
            out.insert("fieldErrors".into(), json!(self.fields));
        }
        Value::Object(out)
    }
}

impl From<Issue> for ApiError {
    fn from(issue: Issue) -> Self {
        let message = format!("Invalid: {}", issue.field);
        let mut e = ApiError::new(400, "INVALID_REQUEST").message(&message);
        e.fields = vec![issue];
        e
    }
}

impl From<sqlx::Error> for ApiError {
    fn from(e: sqlx::Error) -> Self {
        tracing::error!("database error: {e}");
        ApiError::internal()
    }
}

impl IntoResponse for ApiError {
    fn into_response(self) -> Response {
        let status = StatusCode::from_u16(self.status).unwrap_or(StatusCode::INTERNAL_SERVER_ERROR);
        let mut res = (status, Json(self.body())).into_response();
        for (k, v) in &self.headers {
            if let Ok(v) = HeaderValue::from_str(v) {
                res.headers_mut().insert(HeaderName::from_static(k), v);
            }
        }
        res
    }
}
