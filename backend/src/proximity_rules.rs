//! Pure proximity verdict rules — port of `backend/app/proximity_rules.py`.

pub const NEAR: &str = "NEAR";
pub const BORDERLINE: &str = "BORDERLINE";
pub const TOO_FAR: &str = "TOO_FAR";

#[derive(Debug, Clone, Copy)]
pub struct Thresholds {
    pub near_dbm: i64,
    pub floor_dbm: i64,
    pub disagree_db: i64,
}

impl Default for Thresholds {
    fn default() -> Self {
        Self { near_dbm: -58, floor_dbm: -72, disagree_db: 15 }
    }
}

pub fn valid_rssi(value: Option<i64>) -> bool {
    matches!(value, Some(v) if (-110..=-1).contains(&v))
}

pub fn single(rssi: i64, th: &Thresholds) -> &'static str {
    if rssi < th.floor_dbm {
        TOO_FAR
    } else if rssi >= th.near_dbm {
        NEAR
    } else {
        BORDERLINE
    }
}

/// Combines the payer's and (optionally) the merchant's signal strength into one verdict.
pub fn evaluate(payer_rssi: Option<i64>, merchant_rssi: Option<i64>, th: &Thresholds) -> &'static str {
    let payer = match payer_rssi {
        Some(p) if valid_rssi(payer_rssi) => p,
        _ => return TOO_FAR,
    };
    let verdict = single(payer, th);
    let merchant = match merchant_rssi {
        None => return if verdict == TOO_FAR { TOO_FAR } else { BORDERLINE },
        Some(m) if valid_rssi(merchant_rssi) => m,
        Some(_) => return TOO_FAR,
    };
    let other = single(merchant, th);
    if verdict == TOO_FAR || other == TOO_FAR {
        return TOO_FAR;
    }
    if verdict == NEAR && other == NEAR && (payer - merchant).abs() <= th.disagree_db {
        return NEAR;
    }
    BORDERLINE
}

#[cfg(test)]
mod tests {
    use super::*;

    const TH: Thresholds = Thresholds { near_dbm: -58, floor_dbm: -72, disagree_db: 15 };

    #[test]
    fn rssi_validity() {
        assert!(valid_rssi(Some(-1)) && valid_rssi(Some(-110)) && valid_rssi(Some(-60)));
        assert!(!valid_rssi(Some(0)) && !valid_rssi(Some(-111)) && !valid_rssi(None));
    }

    #[test]
    fn single_reading() {
        assert_eq!(single(-50, &TH), NEAR);
        assert_eq!(single(-58, &TH), NEAR);
        assert_eq!(single(-65, &TH), BORDERLINE);
        assert_eq!(single(-72, &TH), BORDERLINE);
        assert_eq!(single(-73, &TH), TOO_FAR);
    }

    #[test]
    fn payer_only_is_never_better_than_borderline() {
        assert_eq!(evaluate(Some(-40), None, &TH), BORDERLINE);
        assert_eq!(evaluate(Some(-80), None, &TH), TOO_FAR);
        assert_eq!(evaluate(None, None, &TH), TOO_FAR);
        assert_eq!(evaluate(Some(0), None, &TH), TOO_FAR);
    }

    #[test]
    fn both_readings() {
        assert_eq!(evaluate(Some(-50), Some(-52), &TH), NEAR);
        assert_eq!(evaluate(Some(-50), Some(-65), &TH), BORDERLINE);
        assert_eq!(evaluate(Some(-50), Some(-80), &TH), TOO_FAR);
        assert_eq!(evaluate(Some(-50), Some(5), &TH), TOO_FAR);
        assert_eq!(evaluate(Some(-80), Some(-50), &TH), TOO_FAR);
    }

    #[test]
    fn disagreement_downgrades_to_borderline() {
        let th = Thresholds { near_dbm: -90, floor_dbm: -100, disagree_db: 10 };
        assert_eq!(evaluate(Some(-60), Some(-80), &th), BORDERLINE);
        assert_eq!(evaluate(Some(-60), Some(-70), &th), NEAR);
    }
}
