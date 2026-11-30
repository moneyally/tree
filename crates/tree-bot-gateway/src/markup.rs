//! `reply_markup` both ways (api.html InlineKeyboardMarkup,
//! InlineKeyboardButton, ReplyKeyboardMarkup, KeyboardButton,
//! ReplyKeyboardRemove, ForceReply) onto the engine's
//! [`tree_client::Button`] and [`tree_client::bot_kit::ReplyMarkup`].
//!
//! Every inline button kind maps: `callback_data`, `url`, `login_url`
//! (opened as its URL; Secretgram has no login widget to authorize with),
//! `switch_inline_query`, `switch_inline_query_current_chat`,
//! `switch_inline_query_chosen_chat`, `copy_text`, `callback_game`,
//! `web_app`. `pay` is refused (money: ⛔).

use serde_json::{json, Value};
use tree_client::bot_kit::{ChosenChats, KeyButton, KeyRequest, ReplyMarkup, SwitchInline};
use tree_client::Button;

use crate::{bad, ApiError};

/// The parsed `reply_markup`: inline buttons, or another markup.
#[derive(Debug, Default, Clone, PartialEq)]
pub struct Markup {
    pub inline: Vec<Vec<Button>>,
    pub other: Option<ReplyMarkup>,
}

fn opt_str(b: &Value, k: &str) -> Option<String> {
    b.get(k).and_then(Value::as_str).map(str::to_string)
}

fn flag(b: &Value, k: &str) -> bool {
    b.get(k).and_then(Value::as_bool).unwrap_or(false)
}

/// One InlineKeyboardButton.
pub fn inline_button(b: &Value) -> Result<Button, ApiError> {
    let text = b["text"].as_str().ok_or_else(|| bad("a button needs text"))?;
    let mut out = Button::link(text, "");
    out.style = opt_str(b, "style");
    if b.get("pay").is_some_and(|v| v.as_bool() == Some(true)) {
        return Err(ApiError(403, "NOT_DECIDED: payments are not built (money features need the owner's decision)".into()));
    }
    if let Some(d) = opt_str(b, "callback_data") {
        out.data = d;
    }
    if let Some(u) = opt_str(b, "url") {
        out.url = Some(u);
    }
    if let Some(l) = b.get("login_url").filter(|v| !v.is_null()) {
        out.url = Some(l["url"].as_str().ok_or_else(|| bad("login_url needs url"))?.to_string());
        out.login = true;
    }
    if let Some(q) = opt_str(b, "switch_inline_query") {
        out.sw = Some(SwitchInline { q, cur: false, chosen: None });
    }
    if let Some(q) = opt_str(b, "switch_inline_query_current_chat") {
        out.sw = Some(SwitchInline { q, cur: true, chosen: None });
    }
    if let Some(c) = b.get("switch_inline_query_chosen_chat").filter(|v| !v.is_null()) {
        out.sw = Some(SwitchInline {
            q: opt_str(c, "query").unwrap_or_default(),
            cur: false,
            chosen: Some(ChosenChats { users: flag(c, "allow_user_chats"), bots: flag(c, "allow_bot_chats"), groups: flag(c, "allow_group_chats"), channels: flag(c, "allow_channel_chats") }),
        });
    }
    if let Some(c) = b.get("copy_text").filter(|v| !v.is_null()) {
        out.copy = Some(c["text"].as_str().ok_or_else(|| bad("copy_text needs text"))?.to_string());
    }
    if b.get("callback_game").is_some_and(|v| !v.is_null()) {
        out.game = true;
    }
    if let Some(w) = b.get("web_app").filter(|v| !v.is_null()) {
        out.web_app = Some(w["url"].as_str().ok_or_else(|| bad("web_app needs url"))?.to_string());
    }
    if !tree_client::bot_kit::valid_button(&out) {
        return Err(bad("Bad Request: BUTTON_TYPE_INVALID: a button has text (1-64) and exactly one of callback_data (1-64 bytes), url, login_url, switch_inline_query*, copy_text, callback_game or web_app"));
    }
    Ok(out)
}

/// One KeyboardButton (a string is a text button).
fn key_button(b: &Value) -> Result<KeyButton, ApiError> {
    if let Some(t) = b.as_str() {
        return Ok(KeyButton { text: t.to_string(), style: None, req: None });
    }
    let text = b["text"].as_str().ok_or_else(|| bad("a keyboard button needs text"))?.to_string();
    let req = if let Some(u) = b.get("request_users").filter(|v| !v.is_null()) {
        Some(KeyRequest::Users {
            id: u["request_id"].as_i64().ok_or_else(|| bad("request_users needs request_id"))?,
            max: u["max_quantity"].as_u64().unwrap_or(1) as u32,
            bot: u.get("user_is_bot").and_then(Value::as_bool),
            name: flag(u, "request_name"),
            username: flag(u, "request_username"),
        })
    } else if let Some(c) = b.get("request_chat").filter(|v| !v.is_null()) {
        Some(KeyRequest::Chat {
            id: c["request_id"].as_i64().ok_or_else(|| bad("request_chat needs request_id"))?,
            channel: flag(c, "chat_is_channel"),
            forum: c.get("chat_is_forum").and_then(Value::as_bool),
            creator: flag(c, "chat_is_created"),
            title: flag(c, "request_title"),
        })
    } else if flag(b, "request_contact") {
        Some(KeyRequest::Contact)
    } else if flag(b, "request_location") {
        Some(KeyRequest::Location)
    } else if let Some(p) = b.get("request_poll").filter(|v| !v.is_null()) {
        Some(KeyRequest::Poll { quiz: p["type"].as_str().map(|t| t == "quiz") })
    } else if let Some(w) = b.get("web_app").filter(|v| !v.is_null()) {
        Some(KeyRequest::WebApp { url: w["url"].as_str().ok_or_else(|| bad("web_app needs url"))?.to_string() })
    } else if b.get("request_managed_bot").is_some_and(|v| !v.is_null()) {
        return Err(bad("request_managed_bot: only people create bots on Secretgram"));
    } else {
        None
    };
    let k = KeyButton { text, style: opt_str(b, "style"), req };
    if !k.is_valid() {
        return Err(bad("a keyboard button has text (1-64), a style danger/success/primary, at most 10 users"));
    }
    Ok(k)
}

/// `reply_markup` as JSON or a JSON string (forms).
pub fn parse(p: &Value) -> Result<Markup, ApiError> {
    let m = match p.get("reply_markup") {
        None | Some(Value::Null) => return Ok(Markup::default()),
        Some(Value::String(s)) if s.trim().is_empty() => return Ok(Markup::default()),
        Some(Value::String(s)) => serde_json::from_str::<Value>(s).map_err(|_| bad("reply_markup is not JSON"))?,
        Some(v) => v.clone(),
    };
    parse_value(&m)
}

pub fn parse_value(m: &Value) -> Result<Markup, ApiError> {
    if let Some(rows) = m.get("inline_keyboard") {
        let mut out = Vec::new();
        for r in rows.as_array().ok_or_else(|| bad("inline_keyboard is rows of buttons"))? {
            let row = r.as_array().ok_or_else(|| bad("inline_keyboard is rows of buttons"))?.iter().map(inline_button).collect::<Result<Vec<_>, _>>()?;
            if !row.is_empty() {
                out.push(row);
            }
        }
        if !tree_client::bots::valid_keyboard(&out) {
            return Err(bad("at most 8 rows of 8 buttons"));
        }
        return Ok(Markup { inline: out, other: None });
    }
    let ph = opt_str(m, "input_field_placeholder");
    let other = if let Some(rows) = m.get("keyboard") {
        let rows = rows
            .as_array()
            .ok_or_else(|| bad("keyboard is rows of buttons"))?
            .iter()
            .map(|r| r.as_array().ok_or_else(|| bad("keyboard is rows of buttons")).and_then(|r| r.iter().map(key_button).collect::<Result<Vec<_>, _>>()))
            .collect::<Result<Vec<_>, _>>()?;
        ReplyMarkup::Keyboard { rows, persistent: flag(m, "is_persistent"), resize: flag(m, "resize_keyboard"), one_time: flag(m, "one_time_keyboard"), ph, sel: flag(m, "selective") }
    } else if flag(m, "remove_keyboard") {
        ReplyMarkup::Remove { sel: flag(m, "selective") }
    } else if flag(m, "force_reply") {
        ReplyMarkup::Force { ph, sel: flag(m, "selective") }
    } else {
        return Err(bad("reply_markup is InlineKeyboardMarkup, ReplyKeyboardMarkup, ReplyKeyboardRemove or ForceReply"));
    };
    if !other.is_valid() {
        return Err(bad("the keyboard is outside the limits (placeholder 1-64 characters)"));
    }
    Ok(Markup { inline: Vec::new(), other: Some(other) })
}

/// An InlineKeyboardButton as JSON.
pub fn button_json(b: &Button) -> Value {
    let mut v = json!({ "text": b.text });
    if let Some(s) = &b.style {
        v["style"] = json!(s);
    }
    match b.kind() {
        "url" if b.login => v["login_url"] = json!({ "url": b.url }),
        "url" => v["url"] = json!(b.url),
        "switch" => {
            let s = b.sw.as_ref().expect("switch");
            match (&s.chosen, s.cur) {
                (Some(c), _) => {
                    v["switch_inline_query_chosen_chat"] = json!({ "query": s.q, "allow_user_chats": c.users, "allow_bot_chats": c.bots, "allow_group_chats": c.groups, "allow_channel_chats": c.channels })
                }
                (None, true) => v["switch_inline_query_current_chat"] = json!(s.q),
                (None, false) => v["switch_inline_query"] = json!(s.q),
            }
        }
        "copy" => v["copy_text"] = json!({ "text": b.copy }),
        "game" => v["callback_game"] = json!({}),
        "web_app" => v["web_app"] = json!({ "url": b.web_app }),
        _ => v["callback_data"] = json!(b.data),
    }
    v
}

pub fn keyboard_json(kb: &[Vec<Button>]) -> Value {
    json!({ "inline_keyboard": kb.iter().map(|r| r.iter().map(button_json).collect::<Vec<_>>()).collect::<Vec<_>>() })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn every_inline_kind_round_trips() {
        let kb = json!({ "inline_keyboard": [
            [{ "text": "A", "callback_data": "a" }, { "text": "Site", "url": "https://example.com" }],
            [{ "text": "Log in", "login_url": { "url": "https://example.com/login" } }, { "text": "Share", "switch_inline_query": "cats" }],
            [{ "text": "Here", "switch_inline_query_current_chat": "" }, { "text": "Pick", "switch_inline_query_chosen_chat": { "query": "x", "allow_user_chats": true, "allow_bot_chats": false, "allow_group_chats": false, "allow_channel_chats": false } }],
            [{ "text": "Copy", "copy_text": { "text": "PROMO" } }, { "text": "App", "web_app": { "url": "https://app.example" } }],
        ]});
        let m = parse_value(&kb).unwrap();
        assert_eq!(m.inline.len(), 4);
        assert_eq!(keyboard_json(&m.inline), kb);
        assert!(parse_value(&json!({ "inline_keyboard": [[{ "text": "x", "pay": true }]] })).is_err(), "money");
        assert!(parse_value(&json!({ "inline_keyboard": [[{ "text": "x", "url": "https://a", "callback_data": "b" }]] })).is_err(), "two kinds");
        assert!(parse_value(&json!({ "inline_keyboard": [[{ "text": "x" }]] })).is_err(), "no kind");
    }

    #[test]
    fn reply_keyboards_parse() {
        let m = parse_value(&json!({ "keyboard": [["Yes", { "text": "Where", "request_location": true }], [{ "text": "Who", "request_users": { "request_id": 7, "max_quantity": 3 } }]], "resize_keyboard": true, "one_time_keyboard": true, "input_field_placeholder": "Choose" })).unwrap();
        match m.other.unwrap() {
            ReplyMarkup::Keyboard { rows, resize, one_time, ph, persistent, sel } => {
                assert_eq!(rows[0][0].text, "Yes");
                assert_eq!(rows[0][1].req, Some(KeyRequest::Location));
                assert!(matches!(rows[1][0].req, Some(KeyRequest::Users { id: 7, max: 3, .. })));
                assert!(resize && one_time && !persistent && !sel);
                assert_eq!(ph.as_deref(), Some("Choose"));
            }
            _ => panic!(),
        }
        assert_eq!(parse_value(&json!({ "remove_keyboard": true, "selective": true })).unwrap().other, Some(ReplyMarkup::Remove { sel: true }));
        assert_eq!(parse_value(&json!({ "force_reply": true, "input_field_placeholder": "Name?" })).unwrap().other, Some(ReplyMarkup::Force { ph: Some("Name?".into()), sel: false }));
    }
}
