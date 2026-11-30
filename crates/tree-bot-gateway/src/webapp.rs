//! The Bot API methods around mini apps (docs/BOTFATHER_SPEC.md 3.10,
//! api.html): answerWebAppQuery, savePreparedInlineMessage,
//! savePreparedKeyboardButton, setUserEmojiStatus,
//! sendChatJoinRequestWebApp, answerChatJoinRequestQuery (setChatMenuButton
//! and getChatMenuButton are in `myself.rs`), and the updates a mini app
//! makes: `message.web_app_data`, `message.users_shared` / `chat_shared`,
//! `message.write_access_allowed`, `chat_join_request` (with `query_id`).
//!
//! **End to end.** The server has no chat keys, so answerWebAppQuery does
//! not post the message: the result is sealed (HPKE) to the launching
//! device, which sends it through MLS "via @bot" (tree-client `webapp.rs`).
//!
//! **Users.** `user_id` is the person's account id (initData `user.id`);
//! the member ids of chat updates (`from.id`) are accepted too and mapped
//! to the account through the chat's roster.

use serde_json::{json, Value};
use tree_client::webapp::WebAppMsg;
use tree_client::{Event, Session};

use crate::{bad, bool_param, chat_json, json_param, push_update, str_param, user_json, ApiError, Shared};

/// The person's account for a `user_id` (account id, or a member id hex of
/// one of the bot's chats).
fn account_of(s: &mut Session, id: &str) -> Result<String, ApiError> {
    if id.is_empty() {
        return Err(bad("user_id is required"));
    }
    if id.len() == 64 && id.bytes().all(|b| b.is_ascii_hexdigit()) {
        for g in s.group_ids()? {
            if let Some(m) = s.members(&g)?.into_iter().find(|m| m.id.to_hex() == id.to_ascii_lowercase()) {
                return m.account.ok_or_else(|| bad("user not found"));
            }
        }
        return Err(bad("user not found"));
    }
    Ok(id.to_string())
}

fn user_param(p: &Value) -> String {
    match p.get("user_id") {
        Some(Value::String(s)) => s.clone(),
        Some(Value::Number(n)) => n.to_string(),
        _ => String::new(),
    }
}

/// An InlineQueryResult as the Bot API checks it (api.html InlineQueryResult:
/// `type` and `id` 1-64 bytes).
fn result(p: &Value) -> Result<Value, ApiError> {
    let r = json_param(p, "result")?.ok_or_else(|| bad("result is required"))?;
    let t = r["type"].as_str().unwrap_or("");
    let id = r["id"].as_str().unwrap_or("");
    if t.is_empty() || id.is_empty() || id.len() > 64 {
        return Err(bad("result must be an InlineQueryResult with type and id (1-64 bytes)"));
    }
    if tree_client::webapp::result_text(&r).is_none() {
        return Err(bad("MESSAGE_EMPTY: the result has no message to send"));
    }
    Ok(r)
}

pub(crate) fn dispatch(shared: &Shared, method: &str, p: &Value) -> Option<Result<Value, ApiError>> {
    let r = match method {
        "answerWebAppQuery" => (|| {
            let q = str_param(p, "web_app_query_id").filter(|q| !q.is_empty()).ok_or_else(|| bad("web_app_query_id is required"))?;
            let r = result(p)?;
            shared.s().gateway_answer_web_app_query(q, &r)?;
            // SentWebAppMessage: inline_message_id only with an inline
            // keyboard (api.html), and the person's message carries none.
            Ok(json!({}))
        })(),
        "savePreparedInlineMessage" => (|| {
            let r = result(p)?;
            let mut s = shared.s();
            let user = account_of(&mut s, &user_param(p))?;
            let allow = json!({
                "allow_user_chats": bool_param(p, "allow_user_chats"),
                "allow_bot_chats": bool_param(p, "allow_bot_chats"),
                "allow_group_chats": bool_param(p, "allow_group_chats"),
                "allow_channel_chats": bool_param(p, "allow_channel_chats"),
            });
            let v = s.gateway_save_prepared(&user, &r, &allow)?;
            Ok(json!({ "id": v["id"], "expiration_date": v["expiration_date"] }))
        })(),
        "savePreparedKeyboardButton" => (|| {
            let b = json_param(p, "button")?.ok_or_else(|| bad("button is required"))?;
            if b["text"].as_str().is_none_or(str::is_empty) {
                return Err(bad("the button needs text"));
            }
            let mut s = shared.s();
            let user = account_of(&mut s, &user_param(p))?;
            let v = s.gateway_save_button(&user, &b)?;
            Ok(json!({ "id": v["id"] }))
        })(),
        "setUserEmojiStatus" => (|| {
            let mut s = shared.s();
            let user = account_of(&mut s, &user_param(p))?;
            let emoji = str_param(p, "emoji_status_custom_emoji_id");
            let until = match p.get("emoji_status_expiration_date") {
                Some(Value::Number(n)) => n.as_i64().unwrap_or(0),
                Some(Value::String(x)) => x.parse().unwrap_or(0),
                _ => 0,
            };
            s.gateway_set_emoji_status(&user, emoji, until)?;
            Ok(json!(true))
        })(),
        "sendChatJoinRequestWebApp" => (|| {
            let q = str_param(p, "chat_join_request_query_id").ok_or_else(|| bad("chat_join_request_query_id is required"))?;
            let url = str_param(p, "web_app_url").ok_or_else(|| bad("web_app_url is required"))?;
            shared.s().gateway_join_webapp(q, url)?;
            Ok(json!(true))
        })(),
        "answerChatJoinRequestQuery" => (|| {
            let q = str_param(p, "chat_join_request_query_id").ok_or_else(|| bad("chat_join_request_query_id is required"))?;
            let res = str_param(p, "result").ok_or_else(|| bad("result is required"))?;
            shared.s().gateway_join_answer(q, res)?;
            Ok(json!(true))
        })(),
        _ => return None,
    };
    Some(r)
}

/// The updates mini apps make (see the module comment); how many were queued.
pub(crate) fn queue(s: &mut Session, e: Event) -> Result<usize, tree_client::Error> {
    match e {
        Event::WebApp { group, from, msg } => {
            let mut m = json!({
                "message_id": hex::encode(rand_id()),
                "from": user_json(s, &group, &from)?,
                "chat": chat_json(s, &group)?,
                "date": crate::now(),
            });
            match msg {
                WebAppMsg::Data { data, button_text } => m["web_app_data"] = json!({ "data": data, "button_text": button_text }),
                WebAppMsg::Shared { request_id, users, chat } => match chat {
                    Some(mut c) => {
                        c["request_id"] = json!(request_id);
                        m["chat_shared"] = c;
                    }
                    None => m["users_shared"] = json!({ "request_id": request_id, "users": users }),
                },
                WebAppMsg::WriteAllowed { from_request, web_app_name } => {
                    let mut w = json!({ "from_request": from_request });
                    if let Some(n) = web_app_name {
                        w["web_app_name"] = json!(n);
                    }
                    m["write_access_allowed"] = w;
                }
                _ => return Ok(0),
            }
            push_update(s, json!({ "message": m }))?;
            Ok(1)
        }
        Event::JoinRequest { group, account } => {
            // ChatJoinRequest (api.html): chat, from, user_chat_id, date,
            // and query_id for a bot that processes join requests.
            let mut r = json!({
                "chat": chat_json(s, &group)?,
                "from": { "id": account, "is_bot": false, "first_name": "" },
                "user_chat_id": account,
                "date": crate::now(),
            });
            // setMySettings supports_join_request_queries (myself.rs).
            let me = s.bot_self()?.unwrap_or_default();
            let supports = s.cached_bot(&me)?.is_some_and(|b| b.settings["supports_join_request_queries"].as_bool() == Some(true));
            if supports {
                if let Ok(q) = s.gateway_join_query(&group, &account) {
                    r["query_id"] = json!(q);
                }
            }
            push_update(s, json!({ "chat_join_request": r }))?;
            Ok(1)
        }
        _ => Ok(0),
    }
}

/// A message id for a service update: unique per gateway (time and a
/// counter, hashed to the engine's 16-byte id shape).
fn rand_id() -> [u8; 16] {
    use sha2::Digest;
    static N: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);
    let t = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_nanos()).unwrap_or(0);
    let n = N.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
    let d = sha2::Sha256::new().chain_update(b"tree/gateway/service-id").chain_update(t.to_be_bytes()).chain_update(n.to_be_bytes()).finalize();
    d[..16].try_into().expect("16 bytes")
}
