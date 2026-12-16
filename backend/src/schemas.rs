//! Request bodies. Parsed by hand from `serde_json::Value` so that malformed input produces the same
//! `INVALID_REQUEST` / `fieldErrors` shape as the Python service (REQUIRED, WRONG_TYPE, TOO_LONG).

use std::collections::HashSet;

use serde::Serialize;
use serde_json::{Map, Value};

use crate::errors::{ApiError, Issue};
use crate::users::UserOut;
use crate::validators::generic;

pub struct Fields<'a> {
    obj: Option<&'a Map<String, Value>>,
    issues: Vec<Issue>,
    seen: HashSet<(String, String)>,
}

impl<'a> Fields<'a> {
    pub fn new(v: &'a Value) -> Self {
        Self { obj: v.as_object(), issues: vec![], seen: HashSet::new() }
    }

    fn push(&mut self, field: &str, code: &str) {
        if self.seen.insert((field.to_string(), code.to_string())) {
            self.issues.push(Issue { field: field.into(), code: code.into(), message: generic(code, field) });
        }
    }

    /// A string field. `max` counts characters, like pydantic's max_length.
    pub fn string(&mut self, name: &str, required: bool, max: Option<usize>) -> Option<String> {
        let obj = self.obj?;
        match obj.get(name) {
            None => {
                if required {
                    self.push(name, "REQUIRED");
                }
                None
            }
            Some(Value::Null) => {
                if required {
                    self.push(name, "WRONG_TYPE");
                }
                None
            }
            Some(Value::String(s)) => {
                if max.is_some_and(|m| s.chars().count() > m) {
                    self.push(name, "TOO_LONG");
                    return None;
                }
                Some(s.clone())
            }
            Some(_) => {
                self.push(name, "WRONG_TYPE");
                None
            }
        }
    }

    pub fn details(&mut self) -> Option<Details> {
        let obj = self.obj?;
        match obj.get("details") {
            None | Some(Value::Null) => None,
            Some(val) if val.is_object() => {
                let mut child = Fields::new(val);
                let d = Details {
                    industry: child.string("industry", false, Some(1000)),
                    phone: child.string("phone", false, Some(1000)),
                    registration_id: child.string("registrationId", false, Some(1000)),
                };
                for i in child.issues {
                    self.push(&i.field, &i.code);
                }
                Some(d)
            }
            Some(_) => {
                self.push("details", "WRONG_TYPE");
                None
            }
        }
    }

    pub fn finish(self) -> Result<(), ApiError> {
        if self.obj.is_none() || !self.issues.is_empty() {
            return Err(ApiError::request_validation(self.issues));
        }
        Ok(())
    }
}

/// Collects pydantic-style request-shape problems (`fieldErrors`) for hand-written body parsers.
#[derive(Default)]
pub struct Issues {
    pub list: Vec<Issue>,
    seen: HashSet<(String, String)>,
}

impl Issues {
    pub fn push(&mut self, field: &str, code: &str) {
        if self.seen.insert((field.to_string(), code.to_string())) {
            self.list.push(Issue { field: field.into(), code: code.into(), message: generic(code, field) });
        }
    }

    pub fn finish(self) -> Result<(), ApiError> {
        if self.list.is_empty() {
            Ok(())
        } else {
            Err(ApiError::request_validation(self.list))
        }
    }

    fn text(&mut self, m: &Map<String, Value>, name: &str, max: Option<usize>) -> Option<String> {
        match m.get(name) {
            Some(Value::String(s)) => {
                if max.is_some_and(|x| s.chars().count() > x) {
                    self.push(name, "TOO_LONG");
                    None
                } else {
                    Some(s.clone())
                }
            }
            _ => {
                self.push(name, "WRONG_TYPE");
                None
            }
        }
    }

    /// Required `str`: missing -> REQUIRED, null/other type -> WRONG_TYPE, too long -> TOO_LONG.
    pub fn req_str(&mut self, m: &Map<String, Value>, name: &str, max: Option<usize>) -> Option<String> {
        if !m.contains_key(name) {
            self.push(name, "REQUIRED");
            return None;
        }
        self.text(m, name, max)
    }

    /// `Optional[str]`: missing or null -> None.
    pub fn opt_str(&mut self, m: &Map<String, Value>, name: &str, max: Option<usize>) -> Option<String> {
        match m.get(name) {
            None | Some(Value::Null) => None,
            Some(_) => self.text(m, name, max),
        }
    }

    /// `str` with a default: missing -> default, null/other type -> WRONG_TYPE.
    pub fn def_str(&mut self, m: &Map<String, Value>, name: &str, max: Option<usize>, default: &str) -> String {
        if !m.contains_key(name) {
            return default.to_string();
        }
        self.text(m, name, max).unwrap_or_default()
    }

    pub fn req_int(&mut self, m: &Map<String, Value>, name: &str) -> Option<i64> {
        match m.get(name) {
            None => {
                self.push(name, "REQUIRED");
                None
            }
            Some(v) => {
                let n = lax_int(v);
                if n.is_none() {
                    self.push(name, "WRONG_TYPE");
                }
                n
            }
        }
    }

    pub fn opt_int(&mut self, m: &Map<String, Value>, name: &str) -> Option<i64> {
        match m.get(name) {
            None | Some(Value::Null) => None,
            Some(v) => {
                let n = lax_int(v);
                if n.is_none() {
                    self.push(name, "WRONG_TYPE");
                }
                n
            }
        }
    }

    /// `bool` with a default of `false`.
    pub fn def_bool(&mut self, m: &Map<String, Value>, name: &str) -> bool {
        match m.get(name) {
            None => false,
            Some(v) => lax_bool(v).unwrap_or_else(|| {
                self.push(name, "WRONG_TYPE");
                false
            }),
        }
    }
}

/// Pydantic-style int: JSON integers, integral floats, bools and numeric strings (out-of-range values saturate).
pub fn lax_int(v: &Value) -> Option<i64> {
    match v {
        Value::Number(n) => n
            .as_i64()
            .or_else(|| n.as_u64().map(|_| i64::MAX))
            .or_else(|| n.as_f64().filter(|f| f.is_finite() && f.fract() == 0.0).map(|f| f as i64)),
        Value::Bool(b) => Some(i64::from(*b)),
        Value::String(s) => s.trim().parse().ok(),
        _ => None,
    }
}

/// Pydantic-style bool: true/false, 0/1 and the usual yes/no strings.
pub fn lax_bool(v: &Value) -> Option<bool> {
    match v {
        Value::Bool(b) => Some(*b),
        Value::Number(n) => match n.as_i64() {
            Some(0) => Some(false),
            Some(1) => Some(true),
            _ => None,
        },
        Value::String(s) => match s.trim().to_lowercase().as_str() {
            "1" | "true" | "t" | "yes" | "y" | "on" => Some(true),
            "0" | "false" | "f" | "no" | "n" | "off" => Some(false),
            _ => None,
        },
        _ => None,
    }
}

pub fn parse_json(bytes: &[u8]) -> Value {
    serde_json::from_slice(bytes).unwrap_or(Value::Null)
}

#[derive(Debug, Default)]
pub struct Details {
    pub industry: Option<String>,
    pub phone: Option<String>,
    pub registration_id: Option<String>,
}

#[derive(Debug)]
pub struct SignUpIn {
    pub name: String,
    pub identifier: Option<String>,
    pub password: String,
    pub account_type: String,
    pub details: Option<Details>,
    pub username: Option<String>,
    pub email: Option<String>,
    pub birthday: Option<String>,
    pub phone_verification_token: Option<String>,
}

impl SignUpIn {
    pub fn parse(v: &Value) -> Result<Self, ApiError> {
        let mut f = Fields::new(v);
        let name = f.string("name", true, Some(1000));
        let identifier = f.string("identifier", false, Some(64));
        let password = f.string("password", true, Some(256));
        let account_type = f.string("accountType", true, Some(32));
        let details = f.details();
        let username = f.string("username", false, Some(64));
        let email = f.string("email", false, Some(320));
        let birthday = f.string("birthday", false, Some(32));
        let phone_verification_token = f.string("phoneVerificationToken", false, Some(256));
        f.finish()?;
        Ok(Self {
            name: name.unwrap_or_default(),
            identifier,
            password: password.unwrap_or_default(),
            account_type: account_type.unwrap_or_default(),
            details,
            username,
            email,
            birthday,
            phone_verification_token,
        })
    }
}

#[derive(Debug)]
pub struct ValidateIn {
    pub field: String,
    pub value: Option<String>,
}

impl ValidateIn {
    pub fn parse(v: &Value) -> Result<Self, ApiError> {
        let mut f = Fields::new(v);
        let field = f.string("field", true, Some(32));
        let value = f.string("value", false, Some(1000));
        f.finish()?;
        Ok(Self { field: field.unwrap_or_default(), value })
    }
}

#[derive(Debug)]
pub struct LoginIn {
    pub identifier: String,
    pub password: String,
}

impl LoginIn {
    pub fn parse(v: &Value) -> Result<Self, ApiError> {
        let mut f = Fields::new(v);
        let identifier = f.string("identifier", true, Some(320));
        let password = f.string("password", true, Some(256));
        f.finish()?;
        Ok(Self { identifier: identifier.unwrap_or_default(), password: password.unwrap_or_default() })
    }
}

#[derive(Debug)]
pub struct SocialLoginIn {
    pub provider: String,
    pub id_token: String,
}

impl SocialLoginIn {
    pub fn parse(v: &Value) -> Result<Self, ApiError> {
        let mut f = Fields::new(v);
        let provider = f.string("provider", true, None);
        let id_token = f.string("idToken", true, None);
        f.finish()?;
        Ok(Self { provider: provider.unwrap_or_default(), id_token: id_token.unwrap_or_default() })
    }
}

#[derive(Debug)]
pub struct SocialSignUpIn {
    pub provider: String,
    pub id_token: String,
    pub identifier: String,
    pub account_type: String,
    pub phone_verification_token: Option<String>,
}

impl SocialSignUpIn {
    pub fn parse(v: &Value) -> Result<Self, ApiError> {
        let mut f = Fields::new(v);
        let provider = f.string("provider", true, None);
        let id_token = f.string("idToken", true, None);
        let identifier = f.string("identifier", true, None);
        let account_type = f.string("accountType", true, None);
        let phone_verification_token = f.string("phoneVerificationToken", false, None);
        f.finish()?;
        Ok(Self {
            provider: provider.unwrap_or_default(),
            id_token: id_token.unwrap_or_default(),
            identifier: identifier.unwrap_or_default(),
            account_type: account_type.unwrap_or_default(),
            phone_verification_token,
        })
    }
}

#[derive(Debug)]
pub struct ResetIn {
    pub identifier: String,
    pub new_password: String,
    pub phone_verification_token: Option<String>,
}

impl ResetIn {
    pub fn parse(v: &Value) -> Result<Self, ApiError> {
        let mut f = Fields::new(v);
        let identifier = f.string("identifier", true, None);
        let new_password = f.string("newPassword", true, Some(256));
        let phone_verification_token = f.string("phoneVerificationToken", false, None);
        f.finish()?;
        Ok(Self {
            identifier: identifier.unwrap_or_default(),
            new_password: new_password.unwrap_or_default(),
            phone_verification_token,
        })
    }
}

#[derive(Debug)]
pub struct RefreshIn {
    pub refresh_token: String,
}

impl RefreshIn {
    pub fn parse(v: &Value) -> Result<Self, ApiError> {
        let mut f = Fields::new(v);
        let refresh_token = f.string("refreshToken", true, None);
        f.finish()?;
        Ok(Self { refresh_token: refresh_token.unwrap_or_default() })
    }
}

#[derive(Debug)]
pub struct SendCodeIn {
    pub phone: String,
}

impl SendCodeIn {
    pub fn parse(v: &Value) -> Result<Self, ApiError> {
        let mut f = Fields::new(v);
        let phone = f.string("phone", true, Some(32));
        f.finish()?;
        Ok(Self { phone: phone.unwrap_or_default() })
    }
}

#[derive(Debug)]
pub struct VerifyIn {
    pub phone: String,
    pub code: String,
}

impl VerifyIn {
    pub fn parse(v: &Value) -> Result<Self, ApiError> {
        let mut f = Fields::new(v);
        let phone = f.string("phone", true, Some(32));
        let code = f.string("code", true, Some(16));
        f.finish()?;
        Ok(Self { phone: phone.unwrap_or_default(), code: code.unwrap_or_default() })
    }
}

#[derive(Debug)]
pub struct ProfileIn {
    pub about: Option<String>,
    pub location: Option<String>,
}

impl ProfileIn {
    pub fn parse(v: &Value) -> Result<Self, ApiError> {
        let mut f = Fields::new(v);
        let about = f.string("about", false, Some(5000));
        let location = f.string("location", false, Some(1000));
        f.finish()?;
        Ok(Self { about, location })
    }
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct TokenOut {
    pub access_token: String,
    pub refresh_token: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub user: Option<UserOut>,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct VerifyOut {
    pub verification_token: String,
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn missing_and_wrong_types() {
        let v = json!({"identifier": 5});
        let e = LoginIn::parse(&v).unwrap_err();
        let codes: Vec<_> = e.fields.iter().map(|i| (i.field.as_str(), i.code.as_str())).collect();
        assert_eq!(codes, vec![("identifier", "WRONG_TYPE"), ("password", "REQUIRED")]);
        assert_eq!(e.message.as_deref(), Some("Invalid: identifier, password"));
    }

    #[test]
    fn too_long() {
        let v = json!({"phone": "1".repeat(33)});
        let e = SendCodeIn::parse(&v).unwrap_err();
        assert_eq!(e.fields[0].code, "TOO_LONG");
    }

    #[test]
    fn non_object_body_has_empty_field_errors() {
        let e = RefreshIn::parse(&json!([1])).unwrap_err();
        assert_eq!(e.body()["fieldErrors"], json!([]));
    }

    #[test]
    fn signup_nested_details() {
        let v = json!({"name":"A","password":"abcdefg1","accountType":"PARTNER","details":{"industry":7}});
        let e = SignUpIn::parse(&v).unwrap_err();
        assert_eq!(e.fields[0].field, "industry");
    }
}
