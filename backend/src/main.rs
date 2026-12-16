use std::net::SocketAddr;
use std::sync::Arc;
use std::time::Duration;

use backend_rust::{
    build_router,
    config::Settings,
    db,
    deps::AppState,
    google::GoogleVerifier,
    otp::build_sender,
    ratelimit::Limiters,
    storage::Storage,
};
use sqlx::postgres::PgPoolOptions;
use tracing_subscriber::EnvFilter;

#[tokio::main]
async fn main() {
    dotenvy::dotenv().ok();
    tracing_subscriber::fmt()
        .with_env_filter(EnvFilter::try_from_default_env().unwrap_or_else(|_| EnvFilter::new("info")))
        .init();
    if let Err(e) = run().await {
        tracing::error!("fatal: {e}");
        std::process::exit(1);
    }
}

async fn run() -> Result<(), String> {
    let settings = Settings::from_env()?;
    let otp = build_sender(&settings)?;
    let pool = PgPoolOptions::new()
        .max_connections(10)
        .acquire_timeout(Duration::from_secs(10))
        .max_lifetime(Duration::from_secs(1800))
        .connect(&settings.database_url)
        .await
        .map_err(|e| format!("cannot connect to PostgreSQL: {e}"))?;
    db::init(&pool).await.map_err(|e| format!("schema setup failed: {e}"))?;

    let storage = Arc::new(Storage::new(&settings));
    storage.ensure_bucket().await?;

    let limiters = Arc::new(Limiters::new());
    let state = AppState {
        pool: pool.clone(),
        google: Arc::new(GoogleVerifier::new(&settings)),
        settings: Arc::new(settings),
        storage,
        limiters: limiters.clone(),
        otp,
    };

    let retention_days = state.settings.tombstone_retention_days;
    tokio::spawn(async move {
        loop {
            if let Err(e) = db::maintenance(&pool, retention_days).await {
                tracing::error!("maintenance failed: {e}");
            }
            limiters.prune();
            tokio::time::sleep(Duration::from_secs(6 * 3600)).await;
        }
    });

    let addr = state.settings.bind_addr.clone();
    let listener = tokio::net::TcpListener::bind(&addr).await.map_err(|e| format!("cannot bind {addr}: {e}"))?;
    tracing::info!("listening on {addr}");
    axum::serve(listener, build_router(state).into_make_service_with_connect_info::<SocketAddr>())
        .with_graceful_shutdown(shutdown_signal())
        .await
        .map_err(|e| e.to_string())
}

/// Resolves on Ctrl+C or, on Unix, SIGTERM (what Docker, systemd and `run-backend.sh stop` send).
async fn shutdown_signal() {
    let ctrl_c = async {
        let _ = tokio::signal::ctrl_c().await;
    };
    #[cfg(unix)]
    let term = async {
        match tokio::signal::unix::signal(tokio::signal::unix::SignalKind::terminate()) {
            Ok(mut s) => {
                s.recv().await;
            }
            Err(_) => std::future::pending::<()>().await,
        }
    };
    #[cfg(not(unix))]
    let term = std::future::pending::<()>();
    tokio::select! {
        _ = ctrl_c => {},
        _ = term => {},
    }
    tracing::info!("shutting down");
}
