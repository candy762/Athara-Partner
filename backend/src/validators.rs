use std::sync::LazyLock;

use chrono::{Datelike, Local, NaiveDate};
use regex::Regex;

use crate::errors::{ApiError, Issue};
use crate::sanitize::{clean_text, MARKUP};

static E164: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"^\+[1-9][0-9]{6,14}$").expect("valid regex"));
static USERNAME: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"^[a-z][a-z0-9_]{2,19}$").expect("valid regex"));
static EMAIL: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"^[^@\s]+@[^@\s]+\.[^@\s]+$").expect("valid regex"));
static CODE: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"^[0-9]{6}$").expect("valid regex"));
static ISO_DATE: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"^[0-9]{4}-[0-9]{2}-[0-9]{2}$").expect("valid regex"));
static COMPACT_DATE: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"^[0-9]{8}$").expect("valid regex"));
const MIN_AGE: i32 = 13;
const ACCOUNT_TYPES: [&str; 2] = ["PERSONAL", "PARTNER"];

fn label(field: &str) -> &str {
    match field {
        "name" => "Name",
        "username" => "Username",
        "email" => "Email",
        "identifier" | "phone" => "Phone number",
        "password" | "newPassword" => "Password",
        "birthday" => "Birthday",
        "accountType" => "Account type",
        "about" => "About",
        "location" => "Location",
        "industry" => "Industry",
        "registrationId" => "Registration ID",
        "code" => "Code",
        other => other,
    }
}

/// Generic message for `code`, naming `who` (a label, or a raw field name for request-shape errors).
pub fn generic(code: &str, who: &str) -> String {
    match code {
        "REQUIRED" => format!("{who} is required."),
        "INVALID" => format!("{who} is not valid."),
        "WRONG_TYPE" => format!("{who} has the wrong type."),
        "TOO_LONG" => format!("{who} is too long."),
        "TOO_SHORT" => format!("{who} is too short."),
        "MARKUP" => format!("{who} cannot contain HTML or markup."),
        "TAKEN" => format!("{who} is already in use."),
        "WEAK" => "Use 8-128 characters with at least one letter and one number.".into(),
        "UNDERAGE" => format!("You must be at least {MIN_AGE} years old."),
        other => other.to_string(),
    }
}

pub fn message(field: &str, code: &str) -> String {
    match (field, code) {
        ("username", "INVALID") => "Username must be 3-20 characters: letters, numbers or underscore, starting with a letter.".into(),
        ("email", "INVALID") => "Enter a valid email address.".into(),
        ("identifier" | "phone", "INVALID") => "Enter a valid phone number with country code.".into(),
        ("birthday", "INVALID") => "Enter a real date (YYYY-MM-DD) that is not in the future.".into(),
        ("code", "INVALID") => "Enter the 6-digit code.".into(),
        _ => generic(code, label(field)),
    }
}

pub fn bad(field: &str, code: &str) -> Issue {
    Issue { field: field.into(), code: code.into(), message: message(field, code) }
}

/// Runs several validators and gathers every problem instead of stopping at the first.
#[derive(Default)]
pub struct Collector {
    pub issues: Vec<Issue>,
}

impl Collector {
    pub fn run<T>(&mut self, r: Result<T, Issue>) -> Option<T> {
        match r {
            Ok(v) => Some(v),
            Err(i) => {
                self.issues.push(i);
                None
            }
        }
    }

    pub fn add(&mut self, field: &str, code: &str) {
        self.issues.push(bad(field, code));
    }

    pub fn has_any(&self, fields: &[&str]) -> bool {
        self.issues.iter().any(|i| fields.contains(&i.field.as_str()))
    }

    pub fn finish(self) -> Result<(), ApiError> {
        if self.issues.is_empty() {
            Ok(())
        } else {
            Err(ApiError::collected(self.issues))
        }
    }
}

fn text(value: Option<&str>, field: &str, max_len: usize, multiline: bool) -> Result<Option<String>, Issue> {
    let Some(value) = value else { return Ok(None) };
    if MARKUP.is_match(value) {
        return Err(bad(field, "MARKUP"));
    }
    let v = clean_text(value, multiline);
    if v.is_empty() {
        return Ok(None);
    }
    if v.chars().count() > max_len {
        return Err(bad(field, "TOO_LONG"));
    }
    Ok(Some(v))
}

pub fn name(value: Option<&str>) -> Result<String, Issue> {
    text(value, "name", 100, false)?.ok_or_else(|| bad("name", "REQUIRED"))
}

pub fn e164(value: Option<&str>, field: &str) -> Result<String, Issue> {
    let v = value.unwrap_or("").trim();
    if v.is_empty() {
        return Err(bad(field, "REQUIRED"));
    }
    if !E164.is_match(v) {
        return Err(bad(field, "INVALID"));
    }
    Ok(v.to_string())
}

fn blank(value: Option<&str>) -> Option<&str> {
    value.filter(|v| !v.trim().is_empty())
}

pub fn username(value: Option<&str>) -> Result<Option<String>, Issue> {
    let Some(value) = blank(value) else { return Ok(None) };
    let v = value.trim().to_lowercase();
    if !USERNAME.is_match(&v) {
        return Err(bad("username", "INVALID"));
    }
    Ok(Some(v))
}

pub fn email(value: Option<&str>) -> Result<Option<String>, Issue> {
    let Some(value) = blank(value) else { return Ok(None) };
    let v = value.trim().to_lowercase();
    if v.chars().count() > 254 || !EMAIL.is_match(&v) {
        return Err(bad("email", "INVALID"));
    }
    Ok(Some(v))
}

/// `None` models a JSON null, which is the wrong type for a password.
pub fn password(value: Option<&str>, field: &str) -> Result<String, Issue> {
    let Some(value) = value else { return Err(bad(field, "WRONG_TYPE")) };
    if value.is_empty() {
        return Err(bad(field, "REQUIRED"));
    }
    let len = value.chars().count();
    if !(8..=128).contains(&len) || !value.chars().any(|c| c.is_alphabetic()) || !value.chars().any(|c| c.is_numeric()) {
        return Err(bad(field, "WEAK"));
    }
    Ok(value.to_string())
}

pub fn birthday(value: Option<&str>) -> Result<Option<String>, Issue> {
    birthday_on(value, Local::now().date_naive())
}

fn birthday_on(value: Option<&str>, today: NaiveDate) -> Result<Option<String>, Issue> {
    let Some(value) = blank(value) else { return Ok(None) };
    let v = value.trim();
    // `YYYY-MM-DD`, or the compact `YYYYMMDD` that Python 3.11+ `date.fromisoformat` also accepts.
    let (y, m, day) = if ISO_DATE.is_match(v) {
        (&v[0..4], &v[5..7], &v[8..10])
    } else if COMPACT_DATE.is_match(v) {
        (&v[0..4], &v[4..6], &v[6..8])
    } else {
        return Err(bad("birthday", "INVALID"));
    };
    let invalid = || bad("birthday", "INVALID");
    let d = NaiveDate::from_ymd_opt(
        y.parse().map_err(|_| invalid())?,
        m.parse().map_err(|_| invalid())?,
        day.parse().map_err(|_| invalid())?,
    )
    .ok_or_else(invalid)?;
    if d.year() < 1900 || d > today {
        return Err(bad("birthday", "INVALID"));
    }
    let cutoff = today
        .with_year(today.year() - MIN_AGE)
        .unwrap_or_else(|| today - chrono::Duration::days(MIN_AGE as i64 * 365 + 3));
    if d > cutoff {
        return Err(bad("birthday", "UNDERAGE"));
    }
    Ok(Some(d.format("%Y-%m-%d").to_string()))
}

pub fn short(value: Option<&str>, field: &str, max_len: usize, multiline: bool) -> Result<Option<String>, Issue> {
    text(value, field, max_len, multiline)
}

/// `None` models a JSON null.
pub fn account_type(value: Option<&str>) -> Result<String, Issue> {
    let Some(value) = value else { return Err(bad("accountType", "WRONG_TYPE")) };
    let v = value.trim().to_uppercase();
    if !ACCOUNT_TYPES.contains(&v.as_str()) {
        return Err(bad("accountType", "INVALID"));
    }
    Ok(v)
}

pub fn otp_code(value: &str) -> Result<String, Issue> {
    let v = value.trim();
    if v.is_empty() {
        return Err(bad("code", "REQUIRED"));
    }
    if !CODE.is_match(v) {
        return Err(bad("code", "INVALID"));
    }
    Ok(v.to_string())
}

#[cfg(test)]
mod tests {
    use super::*;

    fn code_of<T>(r: Result<T, Issue>) -> String {
        match r {
            Ok(_) => "OK".into(),
            Err(i) => i.code,
        }
    }

    #[test]
    fn phone_numbers() {
        assert_eq!(e164(Some(" +639171234567 "), "identifier").unwrap(), "+639171234567");
        assert_eq!(code_of(e164(Some("09171234567"), "identifier")), "INVALID");
        assert_eq!(code_of(e164(None, "identifier")), "REQUIRED");
    }

    #[test]
    fn usernames_are_lowercased_and_blank_is_none() {
        assert_eq!(username(Some(" Ana_01 ")).unwrap(), Some("ana_01".into()));
        assert_eq!(username(Some("  ")).unwrap(), None);
        assert_eq!(code_of(username(Some("1abc"))), "INVALID");
    }

    #[test]
    fn passwords() {
        assert!(password(Some("abcdefg1"), "password").is_ok());
        assert_eq!(code_of(password(Some("abcdefgh"), "password")), "WEAK");
        assert_eq!(code_of(password(Some(""), "password")), "REQUIRED");
        assert_eq!(code_of(password(None, "password")), "WRONG_TYPE");
    }

    #[test]
    fn birthdays() {
        let today = NaiveDate::from_ymd_opt(2026, 6, 15).unwrap();
        assert_eq!(birthday_on(Some("2000-01-31"), today).unwrap(), Some("2000-01-31".into()));
        assert_eq!(code_of(birthday_on(Some("2020-01-01"), today)), "UNDERAGE");
        assert_eq!(code_of(birthday_on(Some("2027-01-01"), today)), "INVALID");
        assert_eq!(code_of(birthday_on(Some("2000-02-30"), today)), "INVALID");
        assert_eq!(birthday_on(Some("20000131"), today).unwrap(), Some("2000-01-31".into()));
        assert_eq!(code_of(birthday_on(Some("20000230"), today)), "INVALID");
        assert_eq!(code_of(birthday_on(Some("2000013"), today)), "INVALID");
        assert_eq!(code_of(birthday_on(Some("1899-12-31"), today)), "INVALID");
    }

    #[test]
    fn messages() {
        assert_eq!(message("identifier", "TAKEN"), "Phone number is already in use.");
        assert_eq!(message("password", "WEAK"), "Use 8-128 characters with at least one letter and one number.");
    }

    #[test]
    fn account_types() {
        assert_eq!(account_type(Some(" partner ")).unwrap(), "PARTNER");
        assert_eq!(code_of(account_type(Some("ADMIN"))), "INVALID");
    }

    #[test]
    fn collector_gathers_issues_in_order() {
        let mut c = Collector::default();
        c.run(name(None));
        c.add("username", "REQUIRED");
        let e = c.finish().unwrap_err();
        assert_eq!(e.message.as_deref(), Some("Invalid: name, username"));
        assert_eq!(e.fields.len(), 2);
    }
}
