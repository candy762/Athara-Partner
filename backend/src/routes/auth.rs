//! `/v1/auth/*` — port of `backend/app/routers/auth.py`.

use axum::{
    body::Bytes,
    extract::State,
    http::StatusCode,
    routing::post,
    Json, Router,
};
use serde_json::{json, Value};
use sqlx::PgConnection;

use crate::config::Settings;
use crate::db::now;
use crate::deps::{AppState, ClientIp};
use crate::errors::ApiError;
use crate::models::RefreshToken;
use crate::schemas::{
    parse_json, LoginIn, RefreshIn, ResetIn, SendCodeIn, SignUpIn, SocialLoginIn, SocialSignUpIn, TokenOut,
    ValidateIn, VerifyIn, VerifyOut,
};
use crate::security::{hash_password_async, hash_token, verify_password_async};
use crate::users::{self, NewUser, UserOut};
use crate::validators::{self as v, Collector};
use crate::phone;

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/signup", post(signup))
        .route("/validate", post(validate_field))
        .route("/login", post(login))
        .route("/social/login", post(social_login))
        .route("/social/signup", post(social_signup))
        .route("/password/reset", post(reset_password))
        .route("/phone/send-code", post(send_code))
        .route("/phone/verify", post(verify_phone))
        .route("/refresh", post(refresh))
        .route("/logout", post(logout))
}

async fn token_out(
    conn: &mut PgConnection,
    s: &Settings,
    user_id: &str,
    family_id: Option<&str>,
) -> Result<TokenOut, ApiError> {
    let (access, refresh) = users::issue_session(&mut *conn, s, user_id, family_id).await?;
    let user = users::get_by_id(&mut *conn, user_id).await?.ok_or_else(ApiError::internal)?;
    Ok(TokenOut { access_token: access, refresh_token: refresh, user: Some(users::user_dto(&user, s)) })
}

async fn revoke_family(conn: &mut PgConnection, family_id: &str, t: i64) -> Result<(), sqlx::Error> {
    sqlx::query("UPDATE refresh_tokens SET revoked_at = $1 WHERE family_id = $2 AND revoked_at IS NULL")
        .bind(t)
        .bind(family_id)
        .execute(conn)
        .await?;
    Ok(())
}

async fn signup(State(st): State<AppState>, ClientIp(ip): ClientIp, body: Bytes) -> Result<Json<TokenOut>, ApiError> {
    let b = SignUpIn::parse(&parse_json(&body))?;
    st.limiters.signup_ip.check(&ip)?;
    let s = &st.settings;

    let mut c = Collector::default();
    let account_type = c.run(v::account_type(Some(&b.account_type)));
    let has_identifier = b.identifier.as_deref().is_some_and(|i| !i.trim().is_empty());
    let identifier = if has_identifier { c.run(v::e164(b.identifier.as_deref(), "identifier")) } else { None };
    let username = c.run(v::username(b.username.as_deref())).flatten();
    let email = c.run(v::email(b.email.as_deref())).flatten();
    let display_name = c.run(v::name(Some(&b.name)));
    let birthday = c.run(v::birthday(b.birthday.as_deref())).flatten();
    let pw = c.run(v::password(Some(&b.password), "password"));
    let (industry, phone_no, registration_id) = match &b.details {
        Some(d) => (
            c.run(v::short(d.industry.as_deref(), "industry", 100, false)).flatten(),
            c.run(v::short(d.phone.as_deref(), "phone", 30, false)).flatten(),
            c.run(v::short(d.registration_id.as_deref(), "registrationId", 100, false)).flatten(),
        ),
        None => (None, None, None),
    };
    if account_type.as_deref() == Some("PERSONAL") && username.is_none() && !c.has_any(&["username"]) {
        c.add("username", "REQUIRED");
    }
    if account_type.as_deref().is_some_and(|t| t != "PERSONAL") && !has_identifier {
        c.add("identifier", "REQUIRED");
    }
    if account_type.is_some() && !has_identifier && username.is_none() && !c.has_any(&["identifier", "username"]) {
        c.add("identifier", "REQUIRED");
    }
    c.finish()?;

    let (Some(account_type), Some(display_name), Some(pw)) = (account_type, display_name, pw) else {
        return Err(ApiError::internal());
    };
    let password_hash = hash_password_async(pw).await?;

    let mut tx = st.pool.begin().await?;
    users::ensure_unique(&mut *tx, identifier.as_deref(), username.as_deref(), email.as_deref()).await?;
    if s.require_phone_verification_signup {
        if let Some(id) = identifier.as_deref() {
            phone::consume_proof(&mut *tx, b.phone_verification_token.as_deref(), Some(id)).await?;
        }
    }
    let user_id = users::create_user(
        &mut *tx,
        NewUser {
            display_name,
            account_type,
            identifier,
            username,
            email,
            birthday,
            password_hash: Some(password_hash),
            industry,
            phone: phone_no,
            registration_id,
            provider: None,
        },
    )
    .await?;
    let out = token_out(&mut *tx, s, &user_id, None).await?;
    tx.commit().await?;
    Ok(Json(out))
}

async fn validate_field(State(st): State<AppState>, ClientIp(ip): ClientIp, body: Bytes) -> Result<Json<Value>, ApiError> {
    let b = ValidateIn::parse(&parse_json(&body))?;
    st.limiters.validate_ip.check(&ip)?;
    let value = b.value.as_deref();
    let normalized: Result<Option<String>, _> = match b.field.as_str() {
        "name" => v::name(value).map(Some),
        "username" => v::username(value),
        "email" => v::email(value),
        "identifier" => v::e164(value, "identifier").map(Some),
        "password" => v::password(value, "password").map(Some),
        "birthday" => v::birthday(value),
        "accountType" => v::account_type(value).map(Some),
        _ => {
            let mut e = ApiError::new(400, "INVALID_REQUEST").message("Invalid: field");
            e.fields = vec![crate::errors::Issue {
                field: "field".into(),
                code: "INVALID".into(),
                message: "Unknown field.".into(),
            }];
            return Err(e);
        }
    };
    let normalized = match normalized {
        Ok(n) => n,
        Err(issue) => return Ok(Json(json!({"valid": false, "code": issue.code, "message": issue.message}))),
    };
    if let Some(n) = normalized.filter(|n| !n.is_empty()) {
        let sql = match b.field.as_str() {
            "username" => Some("SELECT id FROM users WHERE username = $1 LIMIT 1"),
            "email" => Some("SELECT id FROM users WHERE email = $1 LIMIT 1"),
            "identifier" => Some("SELECT id FROM users WHERE identifier = $1 LIMIT 1"),
            _ => None,
        };
        if let Some(sql) = sql {
            let taken: Option<String> = sqlx::query_scalar(sql).bind(n).fetch_optional(&st.pool).await?;
            if taken.is_some() {
                return Ok(Json(json!({"valid": false, "code": "TAKEN", "message": v::message(&b.field, "TAKEN")})));
            }
        }
    }
    Ok(Json(json!({"valid": true})))
}

async fn login(State(st): State<AppState>, ClientIp(ip): ClientIp, body: Bytes) -> Result<Json<TokenOut>, ApiError> {
    let b = LoginIn::parse(&parse_json(&body))?;
    let ident = b.identifier.trim().to_lowercase();
    st.limiters.login_ip.check(&ip)?;
    st.limiters.login_id.check(&ident)?;

    let user = {
        let mut conn = st.pool.acquire().await?;
        users::find_by_login(&mut conn, &ident).await?
    };
    let stored = user.as_ref().and_then(|u| u.password_hash.clone());
    let ok = verify_password_async(b.password, stored).await;
    let Some(user) = user.filter(|_| ok) else {
        return Err(ApiError::new(401, "INVALID_CREDENTIALS"));
    };

    let mut tx = st.pool.begin().await?;
    let out = token_out(&mut *tx, &st.settings, &user.id, None).await?;
    tx.commit().await?;
    Ok(Json(out))
}

async fn social_login(State(st): State<AppState>, ClientIp(ip): ClientIp, body: Bytes) -> Result<Json<TokenOut>, ApiError> {
    let b = SocialLoginIn::parse(&parse_json(&body))?;
    st.limiters.login_ip.check(&ip)?;
    if b.provider.to_lowercase() != "google" {
        return Err(ApiError::new(400, "UNSUPPORTED_PROVIDER"));
    }
    let claims = st.google.verify(&b.id_token).await?;
    let user_id: Option<String> =
        sqlx::query_scalar("SELECT user_id FROM social_identities WHERE provider = 'google' AND subject = $1")
            .bind(&claims.subject)
            .fetch_optional(&st.pool)
            .await?;
    let Some(user_id) = user_id else {
        return Err(ApiError::new(404, "ACCOUNT_NOT_FOUND"));
    };
    let mut tx = st.pool.begin().await?;
    let out = token_out(&mut *tx, &st.settings, &user_id, None).await?;
    tx.commit().await?;
    Ok(Json(out))
}

async fn social_signup(State(st): State<AppState>, ClientIp(ip): ClientIp, body: Bytes) -> Result<Json<TokenOut>, ApiError> {
    let b = SocialSignUpIn::parse(&parse_json(&body))?;
    st.limiters.signup_ip.check(&ip)?;
    let s = &st.settings;
    if b.provider.to_lowercase() != "google" {
        return Err(ApiError::new(400, "UNSUPPORTED_PROVIDER"));
    }
    let account_type = v::account_type(Some(&b.account_type))?;
    let identifier = v::e164(Some(&b.identifier), "identifier")?;
    let claims = st.google.verify(&b.id_token).await?;

    let email_local = claims.email.as_deref().and_then(|e| e.split('@').next()).filter(|x| !x.is_empty());
    let base = claims.name.as_deref().filter(|x| !x.is_empty()).or(email_local).unwrap_or("User");
    let name: String = base.trim().chars().take(100).collect();

    let mut tx = st.pool.begin().await?;
    let exists: Option<String> =
        sqlx::query_scalar("SELECT user_id FROM social_identities WHERE provider = 'google' AND subject = $1")
            .bind(&claims.subject)
            .fetch_optional(&mut *tx)
            .await?;
    if exists.is_some() {
        return Err(ApiError::new(409, "ACCOUNT_EXISTS"));
    }
    users::ensure_unique(&mut *tx, Some(&identifier), None, claims.email.as_deref()).await?;
    if s.require_phone_verification_signup {
        phone::consume_proof(&mut *tx, b.phone_verification_token.as_deref(), Some(&identifier)).await?;
    }
    let user_id = users::create_user(
        &mut *tx,
        NewUser {
            display_name: name,
            account_type,
            identifier: Some(identifier),
            email: claims.email.clone(),
            provider: Some("google".into()),
            ..Default::default()
        },
    )
    .await?;
    sqlx::query("INSERT INTO social_identities (provider, subject, user_id) VALUES ('google', $1, $2)")
        .bind(&claims.subject)
        .bind(&user_id)
        .execute(&mut *tx)
        .await?;
    let out = token_out(&mut *tx, s, &user_id, None).await?;
    tx.commit().await?;
    Ok(Json(out))
}

async fn reset_password(State(st): State<AppState>, ClientIp(ip): ClientIp, body: Bytes) -> Result<Json<UserOut>, ApiError> {
    let b = ResetIn::parse(&parse_json(&body))?;
    st.limiters.login_ip.check(&ip)?;
    let new_password = v::password(Some(&b.new_password), "newPassword")?;
    let user = {
        let mut conn = st.pool.acquire().await?;
        users::find_by_login(&mut conn, &b.identifier).await?
    };
    let Some(user) = user else {
        return Err(ApiError::new(404, "ACCOUNT_NOT_FOUND"));
    };

    let mut tx = st.pool.begin().await?;
    phone::consume_proof(&mut *tx, b.phone_verification_token.as_deref(), user.identifier.as_deref()).await?;
    let hash = hash_password_async(new_password).await?;
    sqlx::query("UPDATE users SET password_hash = $1, updated_at = $2 WHERE id = $3")
        .bind(hash)
        .bind(now())
        .bind(&user.id)
        .execute(&mut *tx)
        .await?;
    users::revoke_all_sessions(&mut *tx, &user.id).await?;
    tx.commit().await?;
    Ok(Json(users::user_dto(&user, &st.settings)))
}

async fn send_code(State(st): State<AppState>, ClientIp(ip): ClientIp, body: Bytes) -> Result<StatusCode, ApiError> {
    let b = SendCodeIn::parse(&parse_json(&body))?;
    st.limiters.otp_ip.check(&ip)?;
    let phone_no = v::e164(Some(&b.phone), "phone")?;
    phone::send_code(&st.pool, &st.settings, st.otp.as_ref(), &phone_no).await?;
    Ok(StatusCode::NO_CONTENT)
}

async fn verify_phone(State(st): State<AppState>, ClientIp(ip): ClientIp, body: Bytes) -> Result<Json<VerifyOut>, ApiError> {
    let b = VerifyIn::parse(&parse_json(&body))?;
    st.limiters.otp_ip.check(&ip)?;
    let phone_no = v::e164(Some(&b.phone), "phone")?;
    let code = v::otp_code(&b.code)?;
    match phone::verify_code(&st.pool, &st.settings, &phone_no, &code).await? {
        Some(token) => Ok(Json(VerifyOut { verification_token: token })),
        None => Err(ApiError::new(400, "INVALID_CODE")),
    }
}

async fn refresh(State(st): State<AppState>, ClientIp(ip): ClientIp, body: Bytes) -> Result<Json<TokenOut>, ApiError> {
    let b = RefreshIn::parse(&parse_json(&body))?;
    st.limiters.refresh_ip.check(&ip)?;
    let s = &st.settings;
    let t = now();

    let mut tx = st.pool.begin().await?;
    let row = sqlx::query_as::<_, RefreshToken>("SELECT * FROM refresh_tokens WHERE token_hash = $1 FOR UPDATE")
        .bind(hash_token(&b.refresh_token))
        .fetch_optional(&mut *tx)
        .await?;
    let result = match row {
        None => None,
        Some(r) if r.revoked_at.is_some() || r.expires_at < t => None,
        Some(r) if r.used_at.is_some_and(|u| t - u > s.refresh_reuse_grace_seconds) => {
            // A rotated token was presented again after the grace period: assume theft, kill the whole family.
            revoke_family(&mut *tx, &r.family_id, t).await?;
            None
        }
        Some(r) => {
            if r.used_at.is_none() {
                sqlx::query("UPDATE refresh_tokens SET used_at = $1 WHERE token_hash = $2")
                    .bind(t)
                    .bind(&r.token_hash)
                    .execute(&mut *tx)
                    .await?;
            }
            Some(token_out(&mut *tx, s, &r.user_id, Some(&r.family_id)).await?)
        }
    };
    // Commit even on failure so a family revocation sticks.
    tx.commit().await?;
    match result {
        Some(out) => Ok(Json(out)),
        None => Err(ApiError::new(401, "INVALID_REFRESH_TOKEN")),
    }
}

async fn logout(State(st): State<AppState>, body: Bytes) -> Result<StatusCode, ApiError> {
    let b = RefreshIn::parse(&parse_json(&body))?;
    let mut tx = st.pool.begin().await?;
    let family: Option<String> = sqlx::query_scalar("SELECT family_id FROM refresh_tokens WHERE token_hash = $1")
        .bind(hash_token(&b.refresh_token))
        .fetch_optional(&mut *tx)
        .await?;
    if let Some(family) = family {
        revoke_family(&mut *tx, &family, now()).await?;
    }
    tx.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}
