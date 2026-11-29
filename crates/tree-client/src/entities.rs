//! Text formatting as entities: ranges of a message text with a type, as the
//! reference app's `MessageEntity` (and the Bot API's) — not markup inside
//! the text (APP_PROTOCOL.md 1.1b). The text a person sees is the text sent;
//! bold, links, quotes ... are ranges over it.
//!
//! Offsets and lengths count UTF-16 code units, as the reference and the Bot
//! API do (`MessageEntity.offset`: "Offset in UTF-16 code units"), so apps
//! on the JVM and the Bot API can use them as they are.
//!
//! Nesting follows the Bot API's rules ("Formatting options"):
//! - two entities that share characters: one lies fully inside the other;
//! - bold, italic, underline, strikethrough and spoiler can contain and be
//!   part of any other entity, except pre and code;
//! - blockquote and expandable_blockquote cannot be nested;
//! - all other entities cannot contain each other.
//!
//! A sender's own device refuses entities that break these rules
//! ([`validate`]); a receiving device drops the ones that do and keeps the
//! rest ([`sanitize`]). Older messages with Tree markup (`fmt`) are still
//! read as before; they carry no entities.

use serde::{Deserialize, Serialize};

/// Most entities a message may carry. Reference
/// `MediaDataController.MAX_STYLE_ENTITIES_COUNT = 1000` (MediaDataController.java:7027):
/// with more, the reference draws none of them, and so do Tree apps.
pub const MAX_ENTITIES: usize = 1000;
/// Longest address of a `text_link` (the apps' link dialog takes 2048).
pub const MAX_URL: usize = 2048;
/// Longest `pre` language name (Tree's limit; the reference sets none).
pub const MAX_LANGUAGE: usize = 32;

/// The type of an entity: the Bot API `MessageEntity.type` names.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Kind {
    Mention,
    Hashtag,
    Cashtag,
    BotCommand,
    Url,
    Email,
    PhoneNumber,
    Bold,
    Italic,
    Underline,
    Strikethrough,
    Spoiler,
    Blockquote,
    ExpandableBlockquote,
    Code,
    Pre,
    TextLink,
    TextMention,
    /// A date and time shown in the reader's own format (reference
    /// `TL_messageEntityFormattedDate`, TLRPC.java:63794; Bot API `date_time`).
    DateTime,
    /// A type a newer app sent; never shown, dropped on receipt.
    #[serde(other)]
    Unknown,
}

impl Kind {
    /// The Bot API name, as apps pass it.
    pub fn as_str(self) -> &'static str {
        match self {
            Kind::Mention => "mention",
            Kind::Hashtag => "hashtag",
            Kind::Cashtag => "cashtag",
            Kind::BotCommand => "bot_command",
            Kind::Url => "url",
            Kind::Email => "email",
            Kind::PhoneNumber => "phone_number",
            Kind::Bold => "bold",
            Kind::Italic => "italic",
            Kind::Underline => "underline",
            Kind::Strikethrough => "strikethrough",
            Kind::Spoiler => "spoiler",
            Kind::Blockquote => "blockquote",
            Kind::ExpandableBlockquote => "expandable_blockquote",
            Kind::Code => "code",
            Kind::Pre => "pre",
            Kind::TextLink => "text_link",
            Kind::TextMention => "text_mention",
            Kind::DateTime => "date_time",
            Kind::Unknown => "unknown",
        }
    }

    /// From the Bot API name; [`Kind::Unknown`] for anything else.
    pub fn parse(s: &str) -> Kind {
        serde_json::from_value(serde_json::Value::String(s.to_string())).unwrap_or(Kind::Unknown)
    }

    /// bold, italic, underline, strikethrough, spoiler: may nest with anything but pre and code.
    pub fn is_style(self) -> bool {
        matches!(self, Kind::Bold | Kind::Italic | Kind::Underline | Kind::Strikethrough | Kind::Spoiler)
    }

    pub fn is_quote(self) -> bool {
        matches!(self, Kind::Blockquote | Kind::ExpandableBlockquote)
    }

    fn is_code(self) -> bool {
        matches!(self, Kind::Code | Kind::Pre)
    }
}

/// One formatted range of a text.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Entity {
    #[serde(rename = "type")]
    pub kind: Kind,
    /// Start, in UTF-16 code units.
    pub offset: u32,
    /// Length, in UTF-16 code units (at least 1).
    pub length: u32,
    /// `text_link` only: the address it opens (http or https). Apps show it
    /// and ask before opening, since the text hides it (reference OpenUrlAlert).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub url: Option<String>,
    /// `pre` only: the programming language (may be absent).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub language: Option<String>,
    /// `text_mention` only: the member mentioned (hex member id).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub user: Option<String>,
    /// `date_time` only: the moment (unix seconds).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub unix_time: Option<i64>,
    /// `date_time` only: how to show it, the Bot API format `r|w?[dD]?[tT]?`
    /// (empty: the text as written; the reader can still see the date).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub date_time_format: Option<String>,
}

impl Entity {
    /// An entity with only a type and a range.
    pub fn new(kind: Kind, offset: u32, length: u32) -> Self {
        Entity { kind, offset, length, url: None, language: None, user: None, unix_time: None, date_time_format: None }
    }

    fn end(&self) -> u64 {
        self.offset as u64 + self.length as u64
    }

    /// `self` and `other` share at least one character.
    fn overlaps(&self, other: &Entity) -> bool {
        (self.offset as u64) < other.end() && (other.offset as u64) < self.end()
    }

    /// `self` lies inside `other` (or covers the same range).
    fn inside(&self, other: &Entity) -> bool {
        other.offset <= self.offset && self.end() <= other.end()
    }
}

/// Length of `s` in UTF-16 code units (how entities count).
pub fn utf16_len(s: &str) -> usize {
    s.encode_utf16().count()
}

/// The Bot API date-time format: `r` alone, or `w?[dD]?[tT]?`.
pub fn valid_date_format(f: &str) -> bool {
    if f == "r" {
        return true;
    }
    let mut rest = f;
    for set in ["w", "dD", "tT"] {
        if let Some(c) = rest.chars().next() {
            if set.contains(c) {
                rest = &rest[1..];
            }
        }
    }
    rest.is_empty()
}

fn web_url(u: &str) -> bool {
    let lower = u.to_ascii_lowercase();
    (lower.starts_with("https://") || lower.starts_with("http://"))
        && u.len() <= MAX_URL
        && !u.chars().any(|c| c.is_whitespace() || c.is_control())
        && u.split("://").nth(1).is_some_and(|rest| !rest.is_empty())
}

/// Why one entity is wrong on its own, if it is (range and fields).
fn field_error(e: &Entity, text: &[u16]) -> Option<String> {
    let k = e.kind.as_str();
    if e.kind == Kind::Unknown {
        return Some("unknown entity type".into());
    }
    if e.length == 0 || e.end() > text.len() as u64 {
        return Some(format!("{k} entity at {} (length {}) is outside the text", e.offset, e.length));
    }
    // An entity must not split a character made of two UTF-16 units.
    let low = |i: usize| text.get(i).is_some_and(|u| (0xDC00..0xE000).contains(u));
    if low(e.offset as usize) || low(e.end() as usize) {
        return Some(format!("{k} entity splits a character"));
    }
    let only = |present: bool, kind: Kind, field: &str| (present && e.kind != kind).then(|| format!("{field} is only for {} entities", kind.as_str()));
    if let Some(err) = only(e.url.is_some(), Kind::TextLink, "url")
        .or_else(|| only(e.language.is_some(), Kind::Pre, "language"))
        .or_else(|| only(e.user.is_some(), Kind::TextMention, "user"))
        .or_else(|| only(e.unix_time.is_some() || e.date_time_format.is_some(), Kind::DateTime, "unix_time"))
    {
        return Some(err);
    }
    match e.kind {
        Kind::TextLink if !e.url.as_deref().is_some_and(web_url) => Some("a text_link needs an http(s) address".into()),
        Kind::Pre if e.language.as_deref().is_some_and(|l| l.chars().count() > MAX_LANGUAGE || l.chars().any(|c| c.is_whitespace() || c.is_control())) => {
            Some(format!("a pre language is one word of at most {MAX_LANGUAGE} characters"))
        }
        Kind::TextMention if !e.user.as_deref().is_some_and(|u| u.len() == 64 && u.bytes().all(|b| b.is_ascii_hexdigit())) => {
            Some("a text_mention names a member id".into())
        }
        Kind::DateTime if e.unix_time.is_none() => Some("a date_time needs unix_time".into()),
        Kind::DateTime if !e.date_time_format.as_deref().is_none_or(valid_date_format) => Some("date_time_format is r|w?[dD]?[tT]?".into()),
        _ => None,
    }
}

/// May `inner` lie inside `outer` (Bot API nesting rules)?
fn may_contain(outer: Kind, inner: Kind) -> bool {
    if inner.is_style() {
        return !outer.is_code();
    }
    if outer.is_style() {
        return !inner.is_code();
    }
    if outer.is_quote() {
        return !inner.is_quote();
    }
    false
}

/// Why `a` and `b` may not both be there, if they may not.
fn pair_error(a: &Entity, b: &Entity) -> Option<String> {
    if !a.overlaps(b) {
        return None;
    }
    let ok = (a.inside(b) && may_contain(b.kind, a.kind)) || (b.inside(a) && may_contain(a.kind, b.kind));
    if ok {
        None
    } else if a.inside(b) || b.inside(a) {
        Some(format!("{} cannot be nested with {}", a.kind.as_str(), b.kind.as_str()))
    } else {
        Some(format!("{} and {} overlap without one containing the other", a.kind.as_str(), b.kind.as_str()))
    }
}

/// Entities in a fixed order: by start, longer first, then by type.
pub fn sort(entities: &mut [Entity]) {
    entities.sort_by(|a, b| a.offset.cmp(&b.offset).then(b.length.cmp(&a.length)).then(a.kind.cmp(&b.kind)));
}

/// Checks the entities a sender gives for `text`: every one on its own and
/// every pair; also refuses the same entity twice and more than
/// [`MAX_ENTITIES`]. Returns them sorted ([`sort`]).
pub fn validate(text: &str, entities: &[Entity]) -> Result<Vec<Entity>, String> {
    if entities.len() > MAX_ENTITIES {
        return Err(format!("at most {MAX_ENTITIES} entities"));
    }
    let units: Vec<u16> = text.encode_utf16().collect();
    let mut v = entities.to_vec();
    sort(&mut v);
    for (i, e) in v.iter().enumerate() {
        if let Some(err) = field_error(e, &units) {
            return Err(err);
        }
        for f in &v[..i] {
            if f == e {
                return Err(format!("the same {} entity twice", e.kind.as_str()));
            }
            if f.offset as u64 >= e.end() {
                break;
            }
            if let Some(err) = pair_error(f, e) {
                return Err(err);
            }
        }
    }
    Ok(v)
}

/// What a receiving device keeps of the entities another device sent:
/// sorted, each one dropped that is wrong on its own or breaks a rule with
/// one kept before it; none at all past [`MAX_ENTITIES`] (as the reference).
pub fn sanitize(text: &str, entities: Vec<Entity>) -> Vec<Entity> {
    if entities.len() > MAX_ENTITIES {
        return Vec::new();
    }
    let units: Vec<u16> = text.encode_utf16().collect();
    let mut v = entities;
    sort(&mut v);
    let mut kept: Vec<Entity> = Vec::with_capacity(v.len());
    for e in v {
        if field_error(&e, &units).is_some() || kept.iter().any(|f| *f == e || pair_error(f, &e).is_some()) {
            continue;
        }
        kept.push(e);
    }
    kept
}

/// The entities a stored message carries (`ents` in its data).
pub fn stored(m: &tree_core::storage::messages::StoredMessage) -> Vec<Entity> {
    if m.kind != "text" {
        return Vec::new();
    }
    m.data
        .as_deref()
        .and_then(|d| serde_json::from_slice::<serde_json::Value>(d).ok())
        .and_then(|v| serde_json::from_value(v["ents"].clone()).ok())
        .unwrap_or_default()
}

/// Puts `entities` into a stored message's data (`ents`), or takes them out.
/// With entities the message is no longer read as markup (`fmt` goes).
pub(crate) fn with_entities(data: Option<Vec<u8>>, entities: &[Entity]) -> Option<Vec<u8>> {
    let mut v: serde_json::Value = data.as_deref().and_then(|d| serde_json::from_slice(d).ok()).unwrap_or_else(|| serde_json::json!({}));
    let Some(o) = v.as_object_mut() else { return data };
    if entities.is_empty() {
        if o.remove("ents").is_none() {
            return data;
        }
    } else {
        o.remove("fmt");
        o.insert("ents".into(), serde_json::to_value(entities).expect("JSON"));
    }
    if o.is_empty() {
        None
    } else {
        Some(serde_json::to_vec(&v).expect("JSON"))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn e(kind: Kind, offset: u32, length: u32) -> Entity {
        Entity::new(kind, offset, length)
    }

    #[test]
    fn nesting_rules_follow_the_bot_api() {
        let t = "hello world and more";
        // Styles nest with each other and with links.
        let link = Entity { url: Some("https://example.com".into()), ..e(Kind::TextLink, 0, 5) };
        assert!(validate(t, &[e(Kind::Bold, 0, 11), e(Kind::Italic, 6, 5), link.clone(), e(Kind::Bold, 0, 5)]).is_ok());
        // A quote holds code and styles, not another quote.
        assert!(validate(t, &[e(Kind::Blockquote, 0, 20), e(Kind::Code, 0, 5), e(Kind::Spoiler, 6, 5)]).is_ok());
        assert!(validate(t, &[e(Kind::Blockquote, 0, 20), e(Kind::ExpandableBlockquote, 0, 5)]).is_err());
        // No styles inside code or pre, no code inside styles.
        assert!(validate(t, &[e(Kind::Pre, 0, 11), e(Kind::Bold, 0, 5)]).is_err());
        assert!(validate(t, &[e(Kind::Bold, 0, 11), e(Kind::Code, 0, 5)]).is_err());
        // Partial overlaps never.
        assert!(validate(t, &[e(Kind::Bold, 0, 6), e(Kind::Italic, 3, 6)]).is_err());
        // Other entities do not contain each other.
        assert!(validate(t, &[link, e(Kind::Code, 0, 2)]).is_err());
        // The same range twice for two styles is fine; the same entity twice is not.
        assert!(validate(t, &[e(Kind::Bold, 0, 5), e(Kind::Italic, 0, 5)]).is_ok());
        assert!(validate(t, &[e(Kind::Bold, 0, 5), e(Kind::Bold, 0, 5)]).is_err());
    }

    #[test]
    fn ranges_count_utf16_and_stay_in_the_text() {
        // "😀" is two UTF-16 units.
        let t = "😀 hi";
        assert_eq!(utf16_len(t), 5);
        assert!(validate(t, &[e(Kind::Bold, 0, 2)]).is_ok());
        assert!(validate(t, &[e(Kind::Bold, 3, 2)]).is_ok());
        assert!(validate(t, &[e(Kind::Bold, 3, 3)]).is_err());
        assert!(validate(t, &[e(Kind::Bold, 1, 2)]).is_err(), "splits the emoji");
        assert!(validate(t, &[e(Kind::Bold, 0, 0)]).is_err());
        assert!(validate(t, &[e(Kind::Unknown, 0, 1)]).is_err());
    }

    #[test]
    fn fields_belong_to_their_types() {
        let t = "see this";
        assert!(validate(t, &[Entity { url: Some("javascript:alert(1)".into()), ..e(Kind::TextLink, 0, 3) }]).is_err());
        assert!(validate(t, &[Entity { url: Some("https://a.b".into()), ..e(Kind::Bold, 0, 3) }]).is_err());
        assert!(validate(t, &[Entity { language: Some("rust".into()), ..e(Kind::Pre, 0, 8) }]).is_ok());
        assert!(validate(t, &[Entity { unix_time: Some(1_700_000_000), date_time_format: Some("wDT".into()), ..e(Kind::DateTime, 0, 3) }]).is_ok());
        assert!(validate(t, &[Entity { unix_time: Some(1_700_000_000), date_time_format: Some("rT".into()), ..e(Kind::DateTime, 0, 3) }]).is_err());
        assert!(validate(t, &[e(Kind::DateTime, 0, 3)]).is_err());
        for f in ["", "r", "w", "d", "D", "t", "T", "wdt", "wDT", "dT"] {
            assert!(valid_date_format(f), "{f}");
        }
        for f in ["rw", "tw", "dd", "x", "Dd"] {
            assert!(!valid_date_format(f), "{f}");
        }
    }

    #[test]
    fn a_receiver_keeps_what_is_valid() {
        let t = "hello world";
        let got = sanitize(t, vec![e(Kind::Italic, 3, 6), e(Kind::Bold, 0, 6), e(Kind::Code, 6, 99), e(Kind::Unknown, 0, 1), e(Kind::Underline, 6, 5)]);
        assert_eq!(got, vec![e(Kind::Bold, 0, 6), e(Kind::Underline, 6, 5)]);
        assert!(sanitize(t, vec![e(Kind::Bold, 0, 1); MAX_ENTITIES + 1]).is_empty());
    }

    #[test]
    fn unknown_types_do_not_break_the_message() {
        let v: Vec<Entity> = serde_json::from_str(r#"[{"type":"bank_card_number","offset":0,"length":2},{"type":"bold","offset":0,"length":2}]"#).unwrap();
        assert_eq!(v[0].kind, Kind::Unknown);
        assert_eq!(sanitize("hi", v), vec![e(Kind::Bold, 0, 2)]);
        assert_eq!(Kind::parse("expandable_blockquote"), Kind::ExpandableBlockquote);
        assert_eq!(Kind::parse("nope"), Kind::Unknown);
    }
}

#[cfg(test)]
#[path = "entities_attack_tests.rs"]
mod attack_tests;
