//! The server's part of the Bot API 10.5 "bot itself" methods
//! (docs/BOTFATHER_SPEC.md 5.3, docs/PARITY.md 13): per-language texts,
//! command lists per scope and language, per-chat menu buttons
//! (migration 0019), and the endpoints the bot's own gateway device uses to
//! read and change its profile. Every write goes through
//! [`crate::bots::apply_profile`], the one place BotFather writes too.
//!
//! The reference for names, limits and shapes is the Bot API 10.5 page
//! (`api.html`): BotCommandScope (line 8311), "Determining list of
//! commands" (8322), setMyName (14821), setChatMenuButton (14981).

use axum::extract::{Path, State};
use axum::Json;
use serde_json::{json, Map, Value};
use sqlx::{Row, SqlitePool};

use crate::auth::{NoBody, Signed};
use crate::bots::{apply_profile, load, platform_on, public_json, Bot, ProfileReq};
use crate::error::{ApiError, ApiResult};
use crate::util::check_id;
use crate::AppState;

/// The texts the Bot API keeps per language: `bots` column -> `bot_texts.field`.
pub const TEXT_FIELDS: &[&str] = &["name", "description", "about"];

/// `language_code`: "" (every language without a dedicated value) or a
/// two-letter ISO 639-1 code (api.html setMyName 14821). Returned lowercase.
pub fn language(code: Option<&str>) -> Result<String, String> {
    let c = code.unwrap_or("").trim();
    if c.is_empty() {
        return Ok(String::new());
    }
    if c.len() == 2 && c.bytes().all(|b| b.is_ascii_alphabetic()) {
        return Ok(c.to_ascii_lowercase());
    }
    Err("language_code is a two-letter ISO 639-1 code".into())
}

/// A chat id as the gateway names chats: the group id in hex.
pub fn chat_ok(c: &str) -> bool {
    (2..=128).contains(&c.len()) && c.len().is_multiple_of(2) && c.bytes().all(|b| b.is_ascii_hexdigit())
}

fn id_str(v: &Value, k: &str) -> Option<String> {
    match v.get(k) {
        Some(Value::String(s)) => Some(s.to_ascii_lowercase()),
        Some(Value::Number(n)) => Some(n.to_string()),
        _ => None,
    }
}

/// A BotCommandScope (api.html 8311-8493) as its storage key; none is
/// BotCommandScopeDefault.
pub fn scope_key(v: Option<&Value>) -> Result<String, String> {
    let Some(v) = v.filter(|v| !v.is_null()) else { return Ok("default".into()) };
    let t = v.get("type").and_then(Value::as_str).unwrap_or("");
    let chat = || -> Result<String, String> {
        let c = id_str(v, "chat_id").ok_or("the scope needs chat_id")?;
        if chat_ok(&c) {
            Ok(c)
        } else {
            Err("chat not found".into())
        }
    };
    match t {
        "default" | "all_private_chats" | "all_group_chats" | "all_chat_administrators" => Ok(t.into()),
        "chat" | "chat_administrators" => Ok(format!("{t}:{}", chat()?)),
        "chat_member" => {
            let c = chat()?;
            let u = id_str(v, "user_id").ok_or("the scope needs user_id")?;
            if !chat_ok(&u) {
                return Err("user not found".into());
            }
            Ok(format!("chat_member:{c}:{u}"))
        }
        _ => Err("unknown BotCommandScope type".into()),
    }
}

/// The scope object back from its key.
pub fn scope_json(key: &str) -> Value {
    let mut p = key.split(':');
    match (p.next(), p.next(), p.next()) {
        (Some("chat_member"), Some(c), Some(u)) => json!({ "type": "chat_member", "chat_id": c, "user_id": u }),
        (Some(t), Some(c), None) => json!({ "type": t, "chat_id": c }),
        (Some(t), _, _) => json!({ "type": t }),
        _ => json!({ "type": "default" }),
    }
}

fn is_chat_scope(key: &str) -> bool {
    key.contains(':')
}

/// What 0019 keeps for a bot: `texts` ({field: {language: value}}),
/// `command_lists` ([{scope, language_code, commands}]) and, with
/// `chats`, the chat-bound lists and `chat_menu_buttons` ({chat: button}).
/// Without `chats` nothing that names a chat (a group id) is included:
/// that view is public.
pub async fn extras(db: &SqlitePool, account: &str, chats: bool) -> Result<Value, sqlx::Error> {
    let mut texts = Map::new();
    for f in TEXT_FIELDS {
        texts.insert((*f).into(), json!({}));
    }
    for r in sqlx::query("SELECT field, language, value FROM bot_texts WHERE bot_account = ? ORDER BY field, language").bind(account).fetch_all(db).await? {
        let f: String = r.try_get("field")?;
        if let Some(Value::Object(m)) = texts.get_mut(&f) {
            m.insert(r.try_get("language")?, json!(r.try_get::<String, _>("value")?));
        }
    }
    let mut lists = Vec::new();
    for r in sqlx::query("SELECT scope, language, commands FROM bot_command_lists WHERE bot_account = ? ORDER BY scope, language").bind(account).fetch_all(db).await? {
        let scope: String = r.try_get("scope")?;
        if is_chat_scope(&scope) && !chats {
            continue;
        }
        let commands: String = r.try_get("commands")?;
        lists.push(json!({
            "scope": scope_json(&scope),
            "language_code": r.try_get::<String, _>("language")?,
            "commands": serde_json::from_str::<Value>(&commands).unwrap_or(json!([])),
        }));
    }
    let mut v = json!({ "texts": texts, "command_lists": lists });
    if chats {
        let mut m = Map::new();
        for r in sqlx::query("SELECT chat, button FROM bot_chat_menu_buttons WHERE bot_account = ? ORDER BY chat").bind(account).fetch_all(db).await? {
            let b: String = r.try_get("button")?;
            m.insert(r.try_get("chat")?, serde_json::from_str(&b).unwrap_or(json!({ "type": "default" })));
        }
        v["chat_menu_buttons"] = Value::Object(m);
    }
    Ok(v)
}

fn merge(v: &mut Value, extra: Value) {
    if let (Some(a), Value::Object(b)) = (v.as_object_mut(), extra) {
        a.extend(b);
    }
}

/// The public view of a bot with its per-language texts and the command
/// lists that name no chat.
pub async fn public_view(db: &SqlitePool, b: &Bot) -> ApiResult<Value> {
    let mut v = public_json(b);
    merge(&mut v, extras(db, &b.account, false).await?);
    Ok(v)
}

/// The owner's extras (everything, chats included) merged into `v`.
pub async fn add_owner_extras(db: &SqlitePool, account: &str, v: &mut Value) -> ApiResult<()> {
    merge(v, extras(db, account, true).await?);
    Ok(())
}

/// What the bot's own gateway reads: the public view, every list and
/// chat menu button, the domain and the default administrator rights.
async fn self_json(db: &SqlitePool, b: &Bot) -> ApiResult<Value> {
    let mut v = public_json(b);
    merge(&mut v, extras(db, &b.account, true).await?);
    v["domain"] = json!(b.domain);
    v["admin_rights_groups"] = json!(b.admin_rights_groups);
    v["admin_rights_channels"] = json!(b.admin_rights_channels);
    Ok(v)
}

/// The bot behind a signed request of its gateway device.
async fn own_bot(state: &AppState, device: &crate::auth::DeviceCtx) -> ApiResult<Bot> {
    platform_on(state).await?;
    let Some(account) = &device.bot else {
        return Err(ApiError::forbidden("ONLY_BOTS", "only a bot's gateway device can do this"));
    };
    load(&state.db, account).await?.ok_or_else(|| ApiError::not_found("no such bot"))
}

/// `GET /v1/bots/gateway/profile` (the bot's gateway device, signed) — the
/// bot's whole profile, for getMy* and getChatMenuButton.
pub async fn gateway_profile(State(state): State<AppState>, req: Signed<NoBody>) -> ApiResult<Json<Value>> {
    let b = own_bot(&state, &req.device).await?;
    Ok(Json(self_json(&state.db, &b).await?))
}

/// `PUT /v1/bots/gateway/profile` (the bot's gateway device, signed) — the
/// Bot API setMy*, deleteMyCommands, setChatMenuButton and setMySettings:
/// the same change BotFather makes with `PUT /v1/bots/{id}/profile`.
pub async fn gateway_set_profile(State(state): State<AppState>, req: Signed<ProfileReq>) -> ApiResult<Json<Value>> {
    let b = own_bot(&state, &req.device).await?;
    apply_profile(&state.db, &b.account, &req.body).await?;
    let b = load(&state.db, &b.account).await?.ok_or_else(ApiError::internal)?;
    Ok(Json(self_json(&state.db, &b).await?))
}

/// `GET /v1/bots/{id}/chats/{chat}` — what a bot set for one chat: its menu
/// button there (MenuButtonDefault when none) and the command lists bound
/// to that chat. Only for a device in that group (the server knows the
/// group's devices from commits); others get `404`.
pub async fn chat_view(State(state): State<AppState>, Path((id, chat)): Path<(String, String)>, req: Signed<NoBody>) -> ApiResult<Json<Value>> {
    platform_on(&state).await?;
    check_id(&id, "bot id")?;
    let chat = chat.to_ascii_lowercase();
    let gid = if chat_ok(&chat) { hex_decode(&chat) } else { None }.ok_or_else(|| ApiError::not_found("no such chat"))?;
    let member = sqlx::query("SELECT 1 FROM group_devices WHERE group_id = ? AND device_id = ?").bind(&gid).bind(&req.device.device_id).fetch_optional(&state.db).await?;
    if member.is_none() || load(&state.db, &id).await?.is_none() {
        return Err(ApiError::not_found("no such chat"));
    }
    let button: Option<String> = sqlx::query_scalar("SELECT button FROM bot_chat_menu_buttons WHERE bot_account = ? AND chat = ?")
        .bind(&id)
        .bind(&chat)
        .fetch_optional(&state.db)
        .await?;
    let all = extras(&state.db, &id, true).await?;
    let mine = |s: &Value| s["chat_id"].as_str() == Some(chat.as_str());
    let lists: Vec<Value> = all["command_lists"].as_array().into_iter().flatten().filter(|l| mine(&l["scope"])).cloned().collect();
    Ok(Json(json!({
        "menu_button": button.and_then(|b| serde_json::from_str::<Value>(&b).ok()).unwrap_or(json!({ "type": "default" })),
        "command_lists": lists,
    })))
}

fn hex_decode(s: &str) -> Option<Vec<u8>> {
    (0..s.len()).step_by(2).map(|i| u8::from_str_radix(s.get(i..i + 2)?, 16).ok()).collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn scopes_round_trip() {
        assert_eq!(scope_key(None).unwrap(), "default");
        assert_eq!(scope_key(Some(&json!({ "type": "all_group_chats" }))).unwrap(), "all_group_chats");
        assert_eq!(scope_key(Some(&json!({ "type": "chat", "chat_id": "AB01" }))).unwrap(), "chat:ab01");
        let k = scope_key(Some(&json!({ "type": "chat_member", "chat_id": "ab01", "user_id": "ff00" }))).unwrap();
        assert_eq!(scope_json(&k), json!({ "type": "chat_member", "chat_id": "ab01", "user_id": "ff00" }));
        assert_eq!(scope_json("chat_administrators:ab01"), json!({ "type": "chat_administrators", "chat_id": "ab01" }));
        for bad in [json!({ "type": "chat" }), json!({ "type": "chat", "chat_id": "@group" }), json!({ "type": "nope" }), json!({ "type": "chat_member", "chat_id": "ab01" })] {
            assert!(scope_key(Some(&bad)).is_err(), "{bad}");
        }
        assert_eq!(language(Some("DE")).unwrap(), "de");
        assert_eq!(language(Some("")).unwrap(), "");
        assert!(language(Some("deu")).is_err() && language(Some("d1")).is_err());
        assert_eq!(hex_decode("ab01"), Some(vec![0xab, 0x01]));
    }
}
