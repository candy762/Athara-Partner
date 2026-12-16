
use serde::Serialize;
use sqlx::PgConnection;

use crate::config::Settings;
use crate::db::now;
use crate::errors::ApiError;
use crate::models::User;
use crate::security::{create_access_token, hash_token, new_opaque_token};

/// The user object returned by the API (null fields are omitted).
#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct UserOut {
    pub id: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub identifier: Option<String>,
    pub display_name: String,
    pub provider: String,
    pub account_type: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub industry: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub phone: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub registration_id: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub username: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub email: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub birthday: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub about: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub location: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub photo_url: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub cover_url: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub logo_url: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub label_url: Option<String>,
}

pub fn user_dto(user: &User, s: &Settings) -> UserOut {
    let media = |kind: &str, etag: Option<String>| -> Option<String> {
        etag.map(|e| format!("{}/v1/me/photo/{}?v={}", s.public_base_url, kind, e))
    };
    UserOut {
        id: user.id.clone(),
        identifier: user.identifier.clone(),
        display_name: user.display_name.clone(),
        provider: user.provider.clone(),
        account_type: user.account_type.clone(),
        industry: user.industry.clone(),
        phone: user.phone.clone(),
        registration_id: user.registration_id.clone(),
        username: user.username.clone(),
        email: user.email.clone(),
        birthday: user.birthday.clone(),
        about: user.about.clone(),
        location: user.location.clone(),
        photo_url: media("profile", user.photo_etag.clone()),
        cover_url: media("cover", user.cover_etag.clone()),
        logo_url: media("logo", user.logo_etag.clone()),
        label_url: media("label", user.label_etag.clone()),
    }
}

/// Public (any signed-in account) URL of a partner's logo, or `None` when the partner has not uploaded one.
pub fn partner_logo_url(s: &Settings, partner_id: &str, etag: Option<&str>) -> Option<String> {
    etag.map(|v| format!("{}/v1/partners/{}/logo?v={}", s.public_base_url, partner_id, v))
}

pub async fn get_by_id(conn: &mut PgConnection, id: &str) -> Result<Option<User>, sqlx::Error> {
    sqlx::query_as::<_, User>("SELECT * FROM users WHERE id = $1").bind(id).fetch_optional(conn).await
}

pub async fn find_by_login(conn: &mut PgConnection, ident: &str) -> Result<Option<User>, sqlx::Error> {
    let ident = ident.trim().to_lowercase();
    let sql = if ident.contains('@') {
        "SELECT * FROM users WHERE email = $1 LIMIT 1"
    } else if ident.starts_with('+') {
        "SELECT * FROM users WHERE identifier = $1 LIMIT 1"
    } else {
        "SELECT * FROM users WHERE username = $1 LIMIT 1"
    };
    sqlx::query_as::<_, User>(sql).bind(ident).fetch_optional(conn).await
}

pub async fn ensure_unique(
    conn: &mut PgConnection,
    identifier: Option<&str>,
    username: Option<&str>,
    email: Option<&str>,
) -> Result<(), ApiError> {
    if let Some(identifier) = identifier {
        let existing: Option<String> =
            sqlx::query_scalar("SELECT account_type FROM users WHERE identifier = $1 LIMIT 1")
                .bind(identifier)
                .fetch_optional(&mut *conn)
                .await?;
        if let Some(t) = existing {
            return Err(ApiError::new(409, "IDENTIFIER_TAKEN").existing_type(&t));
        }
    }
    if let Some(username) = username {
        let hit: Option<String> = sqlx::query_scalar("SELECT id FROM users WHERE username = $1 LIMIT 1")
            .bind(username)
            .fetch_optional(&mut *conn)
            .await?;
        if hit.is_some() {
            return Err(ApiError::new(409, "USERNAME_TAKEN"));
        }
    }
    if let Some(email) = email {
        let hit: Option<String> = sqlx::query_scalar("SELECT id FROM users WHERE email = $1 LIMIT 1")
            .bind(email)
            .fetch_optional(&mut *conn)
            .await?;
        if hit.is_some() {
            return Err(ApiError::new(409, "EMAIL_TAKEN"));
        }
    }
    Ok(())
}

#[derive(Debug, Default)]
pub struct NewUser {
    pub display_name: String,
    pub account_type: String,
    pub provider: Option<String>,
    pub identifier: Option<String>,
    pub username: Option<String>,
    pub email: Option<String>,
    pub birthday: Option<String>,
    pub password_hash: Option<String>,
    pub industry: Option<String>,
    pub phone: Option<String>,
    pub registration_id: Option<String>,
}

pub async fn create_user(conn: &mut PgConnection, u: NewUser) -> Result<String, ApiError> {
    let id = uuid::Uuid::new_v4().to_string();
    let t = now();
    let res = sqlx::query(
        "INSERT INTO users (id, identifier, display_name, provider, account_type, industry, phone, registration_id, \
         username, email, birthday, password_hash, created_at, updated_at) \
         VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12,$13,$13)",
    )
    .bind(&id)
    .bind(&u.identifier)
    .bind(&u.display_name)
    .bind(u.provider.as_deref().unwrap_or("password"))
    .bind(&u.account_type)
    .bind(&u.industry)
    .bind(&u.phone)
    .bind(&u.registration_id)
    .bind(&u.username)
    .bind(&u.email)
    .bind(&u.birthday)
    .bind(&u.password_hash)
    .bind(t)
    .execute(conn)
    .await;
    match res {
        Ok(_) => Ok(id),
        Err(sqlx::Error::Database(e)) => {
            let violated = e.constraint().map(str::to_string).unwrap_or_else(|| e.message().to_string());
            if violated.contains("identifier") {
                return Err(ApiError::new(409, "IDENTIFIER_TAKEN"));
            }
            if violated.contains("username") {
                return Err(ApiError::new(409, "USERNAME_TAKEN"));
            }
            if violated.contains("email") {
                return Err(ApiError::new(409, "EMAIL_TAKEN"));
            }
            Err(sqlx::Error::Database(e).into())
        }
        Err(e) => Err(e.into()),
    }
}

/// Creates a refresh token (in `family_id`, or a new family) and a matching access token.
pub async fn issue_session(
    conn: &mut PgConnection,
    s: &Settings,
    user_id: &str,
    family_id: Option<&str>,
) -> Result<(String, String), ApiError> {
    let t = now();
    let refresh = new_opaque_token();
    let family = family_id.map(str::to_string).unwrap_or_else(|| uuid::Uuid::new_v4().simple().to_string());
    sqlx::query(
        "INSERT INTO refresh_tokens (token_hash, user_id, family_id, created_at, expires_at) VALUES ($1,$2,$3,$4,$5)",
    )
    .bind(hash_token(&refresh))
    .bind(user_id)
    .bind(family)
    .bind(t)
    .bind(t + s.refresh_ttl_days * 86400)
    .execute(conn)
    .await?;
    Ok((create_access_token(user_id, s)?, refresh))
}

pub async fn revoke_all_sessions(conn: &mut PgConnection, user_id: &str) -> Result<(), sqlx::Error> {
    sqlx::query("UPDATE refresh_tokens SET revoked_at = $1 WHERE user_id = $2 AND revoked_at IS NULL")
        .bind(now())
        .bind(user_id)
        .execute(conn)
        .await?;
    Ok(())
}
