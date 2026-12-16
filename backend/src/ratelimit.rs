use std::collections::{HashMap, VecDeque};
use std::sync::Mutex;
use std::time::{Duration, Instant};

use crate::errors::ApiError;

/// In-memory sliding-window limiter (per process, like the Python one).
pub struct RateLimiter {
    limit: usize,
    window: Duration,
    hits: Mutex<HashMap<String, VecDeque<Instant>>>,
}

impl RateLimiter {
    pub fn new(limit: usize, window_seconds: u64) -> Self {
        Self { limit, window: Duration::from_secs(window_seconds), hits: Mutex::new(HashMap::new()) }
    }

    pub fn check(&self, key: &str) -> Result<(), ApiError> {
        let now = Instant::now();
        let mut guard = self.hits.lock().unwrap_or_else(|e| e.into_inner());
        let hits = guard.entry(key.to_string()).or_default();
        while let Some(&first) = hits.front() {
            if now.duration_since(first) >= self.window {
                hits.pop_front();
            } else {
                break;
            }
        }
        if hits.len() >= self.limit {
            let retry = hits
                .front()
                .map(|&f| (f + self.window).saturating_duration_since(now).as_secs() + 1)
                .unwrap_or(1);
            return Err(ApiError::new(429, "RATE_LIMITED").header("retry-after", retry.to_string()));
        }
        hits.push_back(now);
        Ok(())
    }

    pub fn prune(&self) {
        let now = Instant::now();
        let mut guard = self.hits.lock().unwrap_or_else(|e| e.into_inner());
        guard.retain(|_, h| h.back().is_some_and(|&last| now.duration_since(last) < self.window));
    }
}

pub struct Limiters {
    pub login_ip: RateLimiter,
    pub login_id: RateLimiter,
    pub signup_ip: RateLimiter,
    pub otp_ip: RateLimiter,
    pub refresh_ip: RateLimiter,
    pub validate_ip: RateLimiter,
    pub prox_beacon: RateLimiter,
    pub prox_intent: RateLimiter,
    pub prox_claim: RateLimiter,
    pub prox_poll: RateLimiter,
    pub post_create: RateLimiter,
}

impl Limiters {
    pub fn new() -> Self {
        Self {
            login_ip: RateLimiter::new(30, 60),
            login_id: RateLimiter::new(10, 15 * 60),
            signup_ip: RateLimiter::new(10, 60 * 60),
            otp_ip: RateLimiter::new(20, 60 * 60),
            refresh_ip: RateLimiter::new(120, 60),
            validate_ip: RateLimiter::new(60, 60),
            prox_beacon: RateLimiter::new(30, 60),
            prox_intent: RateLimiter::new(30, 60),
            prox_claim: RateLimiter::new(60, 60),
            prox_poll: RateLimiter::new(200, 60),
            post_create: RateLimiter::new(20, 60 * 60),
        }
    }

    pub fn prune(&self) {
        for l in [
            &self.login_ip,
            &self.login_id,
            &self.signup_ip,
            &self.otp_ip,
            &self.refresh_ip,
            &self.validate_ip,
            &self.prox_beacon,
            &self.prox_intent,
            &self.prox_claim,
            &self.prox_poll,
            &self.post_create,
        ] {
            l.prune();
        }
    }
}

impl Default for Limiters {
    fn default() -> Self {
        Self::new()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn blocks_after_limit_per_key() {
        let l = RateLimiter::new(2, 60);
        assert!(l.check("a").is_ok());
        assert!(l.check("a").is_ok());
        let e = l.check("a").unwrap_err();
        assert_eq!(e.status, 429);
        assert_eq!(e.headers[0].0, "retry-after");
        assert!(l.check("b").is_ok());
    }
}
