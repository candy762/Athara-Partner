use std::sync::LazyLock;

use regex::Regex;
use unicode_normalization::UnicodeNormalization;
use unicode_properties::{GeneralCategoryGroup, UnicodeGeneralCategory};

pub static MARKUP: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"<[A-Za-z/!?]").expect("valid regex"));
static BLANK_LINES: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"\n{3,}").expect("valid regex"));

fn is_invisible(c: char) -> bool {
    matches!(c as u32, 0x200B..=0x200F | 0x202A..=0x202E | 0x2060..=0x2064 | 0xFEFF)
}

/// Collapses every run of whitespace other than '\n' into a single space.
fn collapse_spaces(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    let mut in_run = false;
    for c in s.chars() {
        if c.is_whitespace() && c != '\n' {
            if !in_run {
                out.push(' ');
            }
            in_run = true;
        } else {
            in_run = false;
            out.push(c);
        }
    }
    out
}

/// NFC-normalise, drop invisible and control characters, and tidy whitespace.
pub fn clean_text(value: &str, multiline: bool) -> String {
    if value.is_empty() {
        return String::new();
    }
    let v: String = value
        .nfc()
        .filter(|&c| !is_invisible(c))
        .filter(|&c| c == '\n' || c == '\t' || c.general_category_group() != GeneralCategoryGroup::Other)
        .collect();
    if multiline {
        let v = collapse_spaces(&v.replace('\t', " "));
        let joined = v.split('\n').map(str::trim).collect::<Vec<_>>().join("\n");
        BLANK_LINES.replace_all(&joined, "\n\n").trim().to_string()
    } else {
        v.split_whitespace().collect::<Vec<_>>().join(" ")
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn single_line_collapses_whitespace_and_strips_invisible() {
        assert_eq!(clean_text("  Ana \u{200B}  Cruz\n", false), "Ana Cruz");
    }

    #[test]
    fn multiline_keeps_paragraphs() {
        assert_eq!(clean_text("a  b\n\n\n\nc ", true), "a b\n\nc");
    }

    #[test]
    fn markup_detected() {
        assert!(MARKUP.is_match("hi <b>x"));
        assert!(!MARKUP.is_match("1 < 2"));
    }
}
