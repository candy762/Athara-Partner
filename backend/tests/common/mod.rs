//! Shared helpers for the integration tests: a real server on a random port, backed by a real PostgreSQL database.
//!
//! Set `DATABASE_URL_TEST` to a database whose name ends in `_test` (it is migrated, never dropped). Without it every
//! test returns early, so `cargo test` still works on a machine without PostgreSQL.
#![allow(dead_code)]

use std::collections::HashMap;
use std::net::SocketAddr;
use std::sync::{Arc, Mutex};

use backend_rust::{
    build_router,
    config::Settings,
    db,
    deps::AppState,
    google::GoogleVerifier,
    otp::{OtpSender, SendFuture},
    ratelimit::Limiters,
    storage::Storage,
};
use rand::Rng;
use reqwest::header::{HeaderMap, HeaderValue};
use serde_json::{json, Value};
use sqlx::postgres::PgPoolOptions;
use sqlx::PgPool;

/// SMS codes "sent" during a test, by phone number.
#[derive(Default)]
pub struct CapturedCodes(pub Mutex<HashMap<String, String>>);

struct CaptureSender(Arc<CapturedCodes>);

impl OtpSender for CaptureSender {
    fn send<'a>(&'a self, phone: &'a str, code: &'a str) -> SendFuture<'a> {
        Box::pin(async move {
            (self.0).0.lock().unwrap().insert(phone.to_string(), code.to_string());
            Ok(())
        })
    }
}

pub struct TestApp {
    pub base: String,
    pub http: reqwest::Client,
    pub pool: PgPool,
    pub codes: Arc<CapturedCodes>,
}

pub struct Session {
    pub access: String,
    pub refresh: String,
    pub username: String,
    pub phone: String,
}

pub fn rnd_digits(n: usize) -> String {
    let mut r = rand::thread_rng();
    (0..n).map(|_| char::from(b'0' + r.gen_range(0..10u8))).collect()
}

pub fn rnd_hex(n: usize) -> String {
    let mut r = rand::thread_rng();
    (0..n).map(|_| char::from_digit(r.gen_range(0..16u32), 16).unwrap()).collect()
}

/// Starts the API on 127.0.0.1:<random port>. Returns None (test skipped) when DATABASE_URL_TEST is not set.
pub async fn spawn() -> Option<TestApp> {
    let url = match std::env::var("DATABASE_URL_TEST") {
        Ok(u) if !u.trim().is_empty() => u.trim().to_string(),
        _ => {
            eprintln!("DATABASE_URL_TEST is not set: integration test skipped");
            return None;
        }
    };
    let name = url.rsplit('/').next().unwrap_or("").split('?').next().unwrap_or("");
    assert!(name.ends_with("_test"), "DATABASE_URL_TEST must name a database ending in _test, got '{name}'");

    let pool = PgPoolOptions::new().max_connections(5).connect(&url).await.expect("cannot connect to DATABASE_URL_TEST");
    db::init(&pool).await.expect("migrations failed");

    let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
    let addr = listener.local_addr().unwrap();

    let mut settings = Settings::for_tests();
    settings.database_url = url;
    settings.public_base_url = format!("http://{addr}");
    settings.trust_proxy = true; // every test gets its own client IP, so rate limits never leak between tests
    settings.refresh_reuse_grace_seconds = -1; // a reused refresh token is detected at once

    let storage = Arc::new(Storage::new(&settings));
    storage.ensure_bucket().await.expect("integration tests need a running MinIO (S3_ENDPOINT, S3_ACCESS_KEY, S3_SECRET_KEY)");

    let codes = Arc::new(CapturedCodes::default());
    let state = AppState {
        pool: pool.clone(),
        google: Arc::new(GoogleVerifier::new(&settings)),
        settings: Arc::new(settings),
        storage,
        limiters: Arc::new(Limiters::new()),
        otp: Arc::new(CaptureSender(codes.clone())),
    };
    tokio::spawn(async move {
        axum::serve(listener, build_router(state).into_make_service_with_connect_info::<SocketAddr>()).await.unwrap();
    });

    let ip: HeaderValue = format!("10.{}.{}.{}", rand::thread_rng().gen_range(1..250u8), rand::thread_rng().gen_range(1..250u8), rand::thread_rng().gen_range(1..250u8))
        .parse()
        .unwrap();
    let mut headers = HeaderMap::new();
    headers.insert("x-forwarded-for", ip);
    let http = reqwest::Client::builder().default_headers(headers).build().unwrap();
    Some(TestApp { base: format!("http://{addr}"), http, pool, codes })
}

impl TestApp {
    pub async fn call(&self, method: reqwest::Method, path: &str, token: Option<&str>, body: Option<Value>) -> (u16, Value) {
        let mut req = self.http.request(method, format!("{}{}", self.base, path));
        if let Some(t) = token {
            req = req.bearer_auth(t);
        }
        if let Some(b) = body {
            req = req.json(&b);
        }
        let res = req.send().await.expect("request failed");
        let status = res.status().as_u16();
        let text = res.text().await.unwrap_or_default();
        (status, serde_json::from_str(&text).unwrap_or(Value::Null))
    }

    pub async fn get(&self, path: &str, token: Option<&str>) -> (u16, Value) {
        self.call(reqwest::Method::GET, path, token, None).await
    }

    pub async fn post(&self, path: &str, token: Option<&str>, body: Value) -> (u16, Value) {
        self.call(reqwest::Method::POST, path, token, Some(body)).await
    }

    pub async fn put(&self, path: &str, token: Option<&str>, body: Value) -> (u16, Value) {
        self.call(reqwest::Method::PUT, path, token, Some(body)).await
    }

    async fn signup(&self, body: Value, username: String, phone: String) -> Session {
        let (status, v) = self.post("/v1/auth/signup", None, body).await;
        assert_eq!(status, 200, "signup failed: {v}");
        Session {
            access: v["accessToken"].as_str().expect("accessToken").to_string(),
            refresh: v["refreshToken"].as_str().expect("refreshToken").to_string(),
            username,
            phone,
        }
    }

    pub async fn signup_personal(&self) -> Session {
        let username = format!("t{}", rnd_hex(10));
        let phone = format!("+63917{}", rnd_digits(7));
        let body = json!({"name": "Test Person", "password": "Passw0rdX", "accountType": "PERSONAL",
                          "username": username, "identifier": phone, "birthday": "1990-05-01"});
        self.signup(body, username, phone).await
    }

    pub async fn signup_partner(&self) -> Session {
        let username = format!("b{}", rnd_hex(10));
        let phone = format!("+63918{}", rnd_digits(7));
        let body = json!({"name": "Test Cafe", "password": "Passw0rdX", "accountType": "PARTNER",
                          "username": username, "identifier": phone, "details": {"industry": "Food"}});
        self.signup(body, username, phone).await
    }
}
