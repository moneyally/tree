//! Bot API 10.5 "bot itself" methods (api.html 14633-15073): setMyCommands,
//! deleteMyCommands, getMyCommands, setMyName/getMyName,
//! setMyDescription/getMyDescription,
//! setMyShortDescription/getMyShortDescription, setMyProfilePhoto,
//! removeMyProfilePhoto, setChatMenuButton/getChatMenuButton,
//! setMyDefaultAdministratorRights/getMyDefaultAdministratorRights and
//! setMySettings. They read and change the same store BotFather does
//! (server `bots::apply_profile`), signed by the bot's gateway device
//! (`/v1/bots/gateway/profile`).
//!
//! Not here: getMySettings (10.5 has none; getMe returns the settings as
//! BotFullInfo), the managed-bot methods (getManagedBotToken,
//! replaceManagedBotToken, get/setManagedBotAccessSettings: only people
//! create bots on Secretgram).

use serde_json::{json, Map, Value};

use crate::form::Files;
use crate::{bad, bool_param, chat, chat_json, json_param, str_param, ApiError, Shared};

/// BotCommand limits (api.html 8283): 1-32 of a-z, 0-9, _; description 1-256.
const MAX_COMMANDS: usize = 100;

/// ChatAdministratorRights fields that are not "Optional." (api.html 5937):
/// getMyDefaultAdministratorRights always has them.
const RIGHTS_REQUIRED: &[&str] = &[
    "is_anonymous",
    "can_manage_chat",
    "can_delete_messages",
    "can_manage_video_chats",
    "can_restrict_members",
    "can_promote_members",
    "can_change_info",
    "can_invite_users",
    "can_post_stories",
    "can_edit_stories",
    "can_delete_stories",
    "can_send_welcome_messages",
];

/// setMySettings flags kept in the bot's `settings` (api.html 14633).
const SETTING_FLAGS: &[&str] = &[
    "can_connect_to_business",
    "can_manage_bots",
    "supports_guest_queries",
    "supports_join_request_queries",
    "has_topics_enabled",
    "allows_users_to_create_topics",
    "has_topic_sidebar",
    "can_communicate_with_bots",
];

fn profile(shared: &Shared) -> Result<Value, ApiError> {
    Ok(shared.s().own_bot_profile()?)
}

/// Changes the profile, then reads the bot's settings again (getMe, and
/// the device's own settings when can_join_groups changed).
fn set(shared: &Shared, fields: Value) -> Result<Value, ApiError> {
    let s = shared.s();
    s.set_own_bot_profile(&fields)?;
    if let Ok(info) = s.bot_info_fresh() {
        s.apply_bot_settings(&info)?;
        *shared.me.lock().unwrap_or_else(|e| e.into_inner()) = Some(info);
    }
    Ok(json!(true))
}

fn opt_bool(p: &Value, k: &str) -> Result<Option<bool>, ApiError> {
    match p.get(k) {
        None | Some(Value::Null) => Ok(None),
        Some(Value::Bool(b)) => Ok(Some(*b)),
        Some(Value::String(s)) if s == "true" || s == "false" => Ok(Some(s == "true")),
        _ => Err(bad(&format!("{k} must be a Boolean"))),
    }
}

fn language(p: &Value) -> String {
    str_param(p, "language_code").unwrap_or("").trim().to_ascii_lowercase()
}

fn lower_id(v: &Value, k: &str) -> Option<String> {
    match v.get(k) {
        Some(Value::String(s)) => Some(s.to_ascii_lowercase()),
        Some(Value::Number(n)) => Some(n.to_string()),
        _ => None,
    }
}

/// The BotCommandScope as the server stores it (server `bot_api::scope_json`),
/// with chat scopes checked against the chats the bot is in.
fn scope(shared: &Shared, p: &Value) -> Result<Value, ApiError> {
    let Some(v) = json_param(p, "scope")? else { return Ok(json!({ "type": "default" })) };
    let t = v.get("type").and_then(Value::as_str).unwrap_or("");
    match t {
        "default" | "all_private_chats" | "all_group_chats" | "all_chat_administrators" => Ok(json!({ "type": t })),
        "chat" | "chat_administrators" | "chat_member" => {
            let id = lower_id(&v, "chat_id").ok_or_else(|| bad("the scope needs chat_id"))?;
            let mut s = shared.s();
            let gid = chat(&mut s, &json!({ "chat_id": id }))?;
            if t != "chat_member" {
                return Ok(json!({ "type": t, "chat_id": id }));
            }
            let user = lower_id(&v, "user_id").ok_or_else(|| bad("the scope needs user_id"))?;
            if !s.members(&gid)?.iter().any(|m| m.id.to_hex() == user) {
                return Err(bad("user not found"));
            }
            Ok(json!({ "type": t, "chat_id": id, "user_id": user }))
        }
        _ => Err(bad("unsupported BotCommandScope type")),
    }
}

fn commands_param(p: &Value) -> Result<Vec<Value>, ApiError> {
    let list = json_param(p, "commands")?.ok_or_else(|| bad("commands is required"))?;
    let list = list.as_array().ok_or_else(|| bad("commands is an Array of BotCommand"))?;
    if list.len() > MAX_COMMANDS {
        return Err(bad("at most 100 commands can be specified"));
    }
    let mut out = Vec::new();
    for c in list {
        let name = c["command"].as_str().unwrap_or("");
        let desc = c["description"].as_str().unwrap_or("");
        if !(1..=32).contains(&name.len()) || !name.bytes().all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || b == b'_') {
            return Err(bad("a command is 1-32 characters: lowercase English letters, digits and underscores"));
        }
        if desc.trim().is_empty() || desc.chars().count() > 256 {
            return Err(bad("a command description is 1-256 characters"));
        }
        let mut item = json!({ "command": name, "description": desc });
        if c["is_ephemeral"].as_bool() == Some(true) {
            item["is_ephemeral"] = json!(true);
        }
        out.push(item);
    }
    Ok(out)
}

/// The list stored for exactly this scope and language; none is `[]`
/// (api.html getMyCommands: "If commands aren't set, an empty list is returned").
fn stored_commands(prof: &Value, scope: &Value, lang: &str) -> Value {
    if scope["type"] == "default" && lang.is_empty() {
        return prof["commands"].clone();
    }
    prof["command_lists"]
        .as_array()
        .into_iter()
        .flatten()
        .find(|l| l["scope"] == *scope && l["language_code"].as_str() == Some(lang))
        .map(|l| l["commands"].clone())
        .unwrap_or(json!([]))
}

/// `field` for `lang`: the dedicated text, else the default one.
fn text(prof: &Value, field: &str, lang: &str) -> Value {
    if !lang.is_empty() {
        if let Some(v) = prof["texts"][field].get(lang) {
            return v.clone();
        }
    }
    prof[field].clone()
}

/// A private chat of the bot, for setChatMenuButton / getChatMenuButton.
fn private_chat(shared: &Shared, p: &Value) -> Result<Option<String>, ApiError> {
    if p.get("chat_id").is_none_or(Value::is_null) {
        return Ok(None);
    }
    let mut s = shared.s();
    let gid = chat(&mut s, p)?;
    if chat_json(&mut s, &gid)?["type"] != "private" {
        return Err(bad("the menu button is set for private chats only"));
    }
    Ok(Some(hex::encode(gid)))
}

pub(crate) fn dispatch(shared: &Shared, method: &str, p: &Value, files: &Files) -> Option<Result<Value, ApiError>> {
    let r = match method {
        "setMyCommands" => (|| {
            let commands = commands_param(p)?;
            let scope = scope(shared, p)?;
            set(shared, json!({ "commands": commands, "scope": scope, "language_code": language(p) }))
        })(),
        "deleteMyCommands" => (|| {
            let scope = scope(shared, p)?;
            set(shared, json!({ "delete_commands": true, "scope": scope, "language_code": language(p) }))
        })(),
        "getMyCommands" => (|| {
            let scope = scope(shared, p)?;
            Ok(stored_commands(&profile(shared)?, &scope, &language(p)))
        })(),
        "setMyName" => set(shared, json!({ "name": str_param(p, "name").unwrap_or(""), "language_code": language(p) })),
        "getMyName" => profile(shared).map(|v| json!({ "name": text(&v, "name", &language(p)) })),
        "setMyDescription" => set(shared, json!({ "description": str_param(p, "description").unwrap_or(""), "language_code": language(p) })),
        "getMyDescription" => profile(shared).map(|v| json!({ "description": text(&v, "description", &language(p)) })),
        "setMyShortDescription" => set(shared, json!({ "about": str_param(p, "short_description").unwrap_or(""), "language_code": language(p) })),
        "getMyShortDescription" => profile(shared).map(|v| json!({ "short_description": text(&v, "about", &language(p)) })),
        "setMyProfilePhoto" => set_photo(shared, p, files),
        "removeMyProfilePhoto" => set(shared, json!({ "userpic": "" })),
        "setChatMenuButton" => (|| {
            let button = json_param(p, "menu_button")?.unwrap_or(json!({ "type": "default" }));
            match private_chat(shared, p)? {
                None => set(shared, json!({ "menu_button": button })),
                Some(c) => set(shared, json!({ "chat_menu_button": { "chat": c, "menu_button": button } })),
            }
        })(),
        "getChatMenuButton" => (|| {
            let chat = private_chat(shared, p)?;
            let v = profile(shared)?;
            Ok(match chat {
                None => v["menu_button"].clone(),
                Some(c) => v["chat_menu_buttons"].get(&c).cloned().unwrap_or(json!({ "type": "default" })),
            })
        })(),
        "setMyDefaultAdministratorRights" => (|| {
            let rights = json_param(p, "rights")?;
            let col = if bool_param(p, "for_channels") { "admin_rights_channels" } else { "admin_rights_groups" };
            let mut f = Map::new();
            f.insert(col.into(), rights.unwrap_or(Value::Null));
            set(shared, Value::Object(f))
        })(),
        "getMyDefaultAdministratorRights" => (|| {
            let col = if bool_param(p, "for_channels") { "admin_rights_channels" } else { "admin_rights_groups" };
            let v = profile(shared)?;
            let mut out = Map::new();
            for k in RIGHTS_REQUIRED {
                out.insert((*k).into(), json!(false));
            }
            if let Some(m) = v[col].as_object() {
                out.extend(m.clone());
            }
            Ok(Value::Object(out))
        })(),
        "setMySettings" => set_settings(shared, p),
        _ => return None,
    };
    Some(r)
}

/// setMyProfilePhoto: an InputProfilePhotoStatic (a .JPG uploaded with
/// multipart/form-data as `attach://<name>`, api.html 9785). The picture is
/// encrypted and uploaded like BotFather's /setuserpic.
fn set_photo(shared: &Shared, p: &Value, files: &Files) -> Result<Value, ApiError> {
    let photo = json_param(p, "photo")?.ok_or_else(|| bad("photo is required"))?;
    match photo["type"].as_str() {
        Some("static") => {}
        Some("animated") => return Err(bad("animated profile photos are not supported yet")),
        _ => return Err(bad("photo is an InputProfilePhoto")),
    }
    let name = photo["photo"].as_str().and_then(|a| a.strip_prefix("attach://")).ok_or_else(|| bad("upload the photo with multipart/form-data as attach://<file_attach_name>"))?;
    let bytes = files.get(name).ok_or_else(|| bad("the attached photo is missing"))?;
    if !bytes.starts_with(&[0xFF, 0xD8, 0xFF]) {
        return Err(bad("a static profile photo is a .JPG"));
    }
    let reference = shared.s().upload_bot_picture(bytes)?;
    set(shared, json!({ "userpic": reference }))
}

/// setMySettings (api.html 14633): settings not given stay as they are.
fn set_settings(shared: &Shared, p: &Value) -> Result<Value, ApiError> {
    let mut f = Map::new();
    if let Some(b) = opt_bool(p, "supports_inline_queries")? {
        f.insert("inline".into(), json!(b));
    }
    if let Some(t) = str_param(p, "inline_query_placeholder") {
        f.insert("inline_placeholder".into(), json!(t));
    }
    if let Some(b) = opt_bool(p, "needs_inline_query_location")? {
        f.insert("inline_geo".into(), json!(b));
    }
    if p.get("inline_feedback_share_denominator").is_some() {
        let n = crate::u64_param(p, "inline_feedback_share_denominator").ok_or_else(|| bad("inline_feedback_share_denominator must be one of 1, 10, 100, 1000, or 0"))?;
        f.insert("inline_feedback".into(), json!(n));
    }
    if let Some(b) = opt_bool(p, "can_join_groups")? {
        f.insert("join_groups".into(), json!(b));
    }
    if let Some(b) = opt_bool(p, "can_read_all_group_messages")? {
        f.insert("privacy_mode".into(), json!(!b));
    }
    let mut settings = Map::new();
    for k in SETTING_FLAGS {
        if let Some(b) = opt_bool(p, k)? {
            settings.insert((*k).into(), json!(b));
        }
    }
    if let Some(m) = str_param(p, "callback_query_mode") {
        settings.insert("callback_query_mode".into(), json!(m));
    }
    if !settings.is_empty() {
        f.insert("settings".into(), Value::Object(settings));
    }
    if f.is_empty() {
        return Ok(json!(true));
    }
    set(shared, Value::Object(f))
}
