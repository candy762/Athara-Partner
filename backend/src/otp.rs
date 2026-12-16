use std::future::Future;
use std::pin::Pin;
use std::sync::Arc;

use crate::config::Settings;

pub type SendFuture<'a> = Pin<Box<dyn Future<Output = Result<(), String>> + Send + 'a>>;

/// Delivers one-time codes. Select an implementation with OTP_SENDER (`console` for development, `globelabs`).
pub trait OtpSender: Send + Sync {
    fn send<'a>(&'a self, phone: &'a str, code: &'a str) -> SendFuture<'a>;
}

pub struct ConsoleOtpSender;

impl OtpSender for ConsoleOtpSender {
    fn send<'a>(&'a self, phone: &'a str, code: &'a str) -> SendFuture<'a> {
        Box::pin(async move {
            tracing::warn!("OTP for {phone}: {code}");
            Ok(())
        })
    }
}

/// Globe Labs SMS-MT (https://devapi.globelabs.com.ph/smsmessaging/v1/outbound/{shortcode}/requests).
/// Globe Labs only delivers to numbers that granted the app (subscriber consent workflow) unless Globe disabled
/// that workflow for the account; set GLOBELABS_ACCESS_TOKEN to the token Globe gives you for it.
pub struct GlobeLabsSender {
    client: reqwest::Client,
    url: String,
    shortcode: String,
    access_token: Option<String>,
}

impl GlobeLabsSender {
    pub fn new(s: &Settings) -> Result<Self, String> {
        if s.globelabs_shortcode.is_empty() {
            return Err("OTP_SENDER=globelabs needs GLOBELABS_SHORTCODE (the last digits of your Globe Labs shortcode)".into());
        }
        let client = reqwest::Client::builder()
            .timeout(std::time::Duration::from_secs(10))
            .build()
            .map_err(|e| format!("cannot build the Globe Labs HTTP client: {e}"))?;
        Ok(Self {
            client,
            url: format!("{}/smsmessaging/v1/outbound/{}/requests", s.globelabs_base_url, s.globelabs_shortcode),
            shortcode: s.globelabs_shortcode.clone(),
            access_token: s.globelabs_access_token.clone(),
        })
    }
}

/// The text of the SMS. Globe Labs limits a message to 160 characters.
pub fn otp_message(code: &str) -> String {
    format!("Your Athara code is {code}. It expires soon. Never share it with anyone.")
}

/// Request body of the SMS-MT call.
pub fn globelabs_payload(shortcode: &str, phone: &str, message: &str) -> serde_json::Value {
    serde_json::json!({
        "outboundSMSMessageRequest": {
            "senderAddress": shortcode,
            "outboundSMSTextMessage": { "message": message },
            "address": phone,
        }
    })
}

impl OtpSender for GlobeLabsSender {
    fn send<'a>(&'a self, phone: &'a str, code: &'a str) -> SendFuture<'a> {
        Box::pin(async move {
            let body = globelabs_payload(&self.shortcode, phone, &otp_message(code));
            let mut req = self.client.post(&self.url).json(&body);
            if let Some(token) = &self.access_token {
                req = req.query(&[("access_token", token.as_str())]);
            }
            // `without_url`: the URL carries the access token and must not end up in logs.
            let res = req.send().await.map_err(|e| format!("Globe Labs request failed: {}", e.without_url()))?;
            let status = res.status();
            if status.is_success() {
                return Ok(());
            }
            let text = res.text().await.unwrap_or_default();
            let text: String = text.chars().take(200).collect();
            Err(format!("Globe Labs answered HTTP {status}: {text}"))
        })
    }
}

pub fn build_sender(s: &Settings) -> Result<Arc<dyn OtpSender>, String> {
    if s.otp_sender == "globelabs" {
        return Ok(Arc::new(GlobeLabsSender::new(s)?));
    }
    if s.otp_sender == "console" {
        if s.is_production() {
            return Err("OTP_SENDER=console is not allowed in production: use OTP_SENDER=globelabs".into());
        }
        return Ok(Arc::new(ConsoleOtpSender));
    }
    Err(format!("Unknown OTP_SENDER '{}'", s.otp_sender))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn message_fits_one_sms() {
        assert!(otp_message("123456").chars().count() <= 160);
        assert!(otp_message("123456").contains("123456"));
    }

    #[test]
    fn payload_shape() {
        let v = globelabs_payload("1234", "+639171234567", "hi");
        assert_eq!(v["outboundSMSMessageRequest"]["senderAddress"], "1234");
        assert_eq!(v["outboundSMSMessageRequest"]["address"], "+639171234567");
        assert_eq!(v["outboundSMSMessageRequest"]["outboundSMSTextMessage"]["message"], "hi");
    }

    #[test]
    fn globelabs_needs_a_shortcode() {
        let mut s = Settings::for_tests();
        s.otp_sender = "globelabs".into();
        assert!(build_sender(&s).is_err());
        s.globelabs_shortcode = "1234".into();
        assert!(build_sender(&s).is_ok());
    }
}
