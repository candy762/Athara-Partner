use sqlx::FromRow;

#[derive(Debug, Clone, FromRow)]
pub struct User {
    pub id: String,
    pub identifier: Option<String>,
    pub display_name: String,
    pub provider: String,
    pub account_type: String,
    pub industry: Option<String>,
    pub phone: Option<String>,
    pub registration_id: Option<String>,
    pub username: Option<String>,
    pub email: Option<String>,
    pub birthday: Option<String>,
    pub about: Option<String>,
    pub location: Option<String>,
    pub password_hash: Option<String>,
    pub photo_etag: Option<String>,
    pub cover_etag: Option<String>,
    pub logo_etag: Option<String>,
    pub label_etag: Option<String>,
    pub created_at: i64,
    pub updated_at: i64,
}

#[derive(Debug, Clone, FromRow)]
pub struct RefreshToken {
    pub token_hash: String,
    pub user_id: String,
    pub family_id: String,
    pub created_at: i64,
    pub expires_at: i64,
    pub used_at: Option<i64>,
    pub revoked_at: Option<i64>,
}

#[derive(Debug, Clone, FromRow)]
pub struct PhoneCode {
    pub phone: String,
    pub code_hash: String,
    pub expires_at: i64,
    pub attempts: i32,
    pub sent_at: i64,
    pub send_count: i32,
    pub window_start: i64,
}
