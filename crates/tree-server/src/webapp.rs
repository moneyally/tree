//! Mini apps: the server's part (docs/BOTFATHER_SPEC.md 3, 7.3, 7.4).
//!
//! **initData.** A person's device asks for a launch (`POST /v1/webapp/launch`);
//! the server answers with the `initData` string the mini app receives
//! (`tgWebAppData`), in the format of the Bot API documentation
//! ("Validating data received via the Mini App", third-party validation):
//! URL-encoded `key=value` pairs, and `signature`, the base64url Ed25519
//! signature of the data-check string
//!
//! ```text
//! "<bot_id>:WebAppData\n" + "\n".join(sorted("key=value" for every field but hash and signature))
//! ```
//!
//! made with **this server's own** web app key (Ed25519, a random seed kept
//! in `server_secrets` as `webapp`; public key at `GET /v1/webapp/key`).
//! The bot token is never used (the server keeps only an HMAC of it), so
//! there is no `hash`: a bot checks `signature` with the server's public key.
//!
//! What the server signs is what it knows: `user.id` (the account),
//! `user.username` only when it is that account's registered @username,
//! `user.is_premium` (premium table), `user.allows_write_to_pm`
//! (requestWriteAccess), `auth_date`, `query_id`. The display name and
//! language come from the person's own device, as a profile name does.
//! `chat_instance` is computed by the device (tree-client `webapp.rs`), not
//! the MLS group id.
//!
//! **query_id** is bound to (bot, user, device, chat_instance), answered at
//! most once, and expires ([`QUERY_TTL`]). `answerWebAppQuery` does not put a
//! message in the chat (the server has no chat keys): the gateway seals the
//! InlineQueryResult to the launch's X25519 key with HPKE (RFC 9180) and the
//! server keeps the sealed bytes for the launching device, which sends the
//! message itself through MLS ("via @bot"). Prepared inline messages are
//! sealed the same way, to the person's latest launch of that bot.
//!
//! **CloudStorage** is stored opaque: an HMAC of the key and the AEAD-sealed
//! key and value, under a key only the person's own devices have.

use std::collections::BTreeMap;

use axum::extract::{Path, State};
use axum::Json;
use ed25519_dalek::{Signature, Signer, SigningKey, Verifier, VerifyingKey};
use serde::Deserialize;
use serde_json::{json, Value};
use sqlx::{Row, SqlitePool};

use crate::auth::{DeviceCtx, NoBody, Signed};
use crate::bots::{load, platform_on, username_hash, web_url};
use crate::error::{ApiError, ApiResult};
use crate::util::{b64, check_id, new_id, now_secs, random_bytes, unb64};
use crate::{json_body, AppState};

/// How long a launch (and its query_id) can be answered (seconds).
pub const QUERY_TTL: i64 = 24 * 3600;
/// How long a prepared message or button stays usable (seconds).
pub const PREPARED_TTL: i64 = 24 * 3600;
/// Join request queries (Bot API 10.1: the bot answers within 10 seconds,
/// the person then has the mini app; kept a day).
pub const JOIN_TTL: i64 = 24 * 3600;
/// CloudStorage limits (webapps "CloudStorage": 1024 keys per user per bot,
/// values up to 4096 characters). The stored value is sealed: room for the
/// key, 4096 characters of UTF-8 and the AEAD overhead.
pub const MAX_CLOUD_KEYS: i64 = 1024;
pub const MAX_CLOUD_VALUE: usize = 128 + 4 * 4096 + 64;
/// Largest sealed answer or prepared message (bytes, base64).
pub const MAX_SEALED: usize = 64 * 1024;

/// The launch kinds (BOTFATHER_SPEC 3.1).
pub const KINDS: &[&str] = &["main", "keyboard", "inline_button", "menu", "inline_mode", "direct", "attach", "join_request", "settings"];
/// Kinds whose initData carries a query_id the bot may answer.
const QUERY_KINDS: &[&str] = &["inline_button", "menu", "attach"];

/// The web app signing key, made once and kept in the database.
pub async fn signing_key(db: &SqlitePool) -> Result<SigningKey, sqlx::Error> {
    let read = |v: Vec<u8>| -> Result<SigningKey, sqlx::Error> {
        let seed: [u8; 32] = v.as_slice().try_into().map_err(|_| sqlx::Error::Protocol("the stored web app key is damaged".into()))?;
        Ok(SigningKey::from_bytes(&seed))
    };
    if let Some(r) = sqlx::query("SELECT value FROM server_secrets WHERE name = 'webapp'").fetch_optional(db).await? {
        return read(r.try_get("value")?);
    }
    let seed: [u8; 32] = random_bytes();
    sqlx::query("INSERT OR IGNORE INTO server_secrets (name, value) VALUES ('webapp', ?)").bind(seed.as_slice()).execute(db).await?;
    let r = sqlx::query("SELECT value FROM server_secrets WHERE name = 'webapp'").fetch_one(db).await?;
    read(r.try_get("value")?)
}

// ---------------------------------------------------------------------------
// initData (pure functions, test vectors in tests/webapp.rs)

/// Percent-encoding of a value as `URLSearchParams` would accept it
/// (everything but the unreserved characters of RFC 3986).
pub fn pct(s: &str) -> String {
    let mut o = String::with_capacity(s.len());
    for b in s.bytes() {
        if b.is_ascii_alphanumeric() || matches!(b, b'-' | b'_' | b'.' | b'~') {
            o.push(b as char);
        } else {
            o.push_str(&format!("%{b:02X}"));
        }
    }
    o
}

/// The inverse of [`pct`] (also `+` as space, as forms send it).
pub fn unpct(s: &str) -> Option<String> {
    let b = s.as_bytes();
    let mut out = Vec::with_capacity(b.len());
    let mut i = 0;
    while i < b.len() {
        match b[i] {
            b'%' => {
                let h = std::str::from_utf8(b.get(i + 1..i + 3)?).ok()?;
                out.push(u8::from_str_radix(h, 16).ok()?);
                i += 3;
            }
            b'+' => {
                out.push(b' ');
                i += 1;
            }
            c => {
                out.push(c);
                i += 1;
            }
        }
    }
    String::from_utf8(out).ok()
}

/// The data-check string of the Ed25519 (third-party) validation.
pub fn check_string(bot_id: &str, fields: &BTreeMap<String, String>) -> String {
    let mut s = format!("{bot_id}:WebAppData");
    for (k, v) in fields {
        if k == "hash" || k == "signature" {
            continue;
        }
        s.push('\n');
        s.push_str(k);
        s.push('=');
        s.push_str(v);
    }
    s
}

/// Signs `fields` for `bot_id`: the initData string, `signature` last.
pub fn sign_init_data(key: &SigningKey, bot_id: &str, fields: &BTreeMap<String, String>) -> String {
    let sig = key.sign(check_string(bot_id, fields).as_bytes());
    let mut parts: Vec<String> = fields.iter().filter(|(k, _)| *k != "hash" && *k != "signature").map(|(k, v)| format!("{k}={}", pct(v))).collect();
    parts.push(format!("signature={}", crate::util::b64_url(&sig.to_bytes())));
    parts.join("&")
}

/// Splits an initData string into its fields (values decoded).
pub fn parse_init_data(init_data: &str) -> Option<BTreeMap<String, String>> {
    let mut m = BTreeMap::new();
    for p in init_data.split('&').filter(|p| !p.is_empty()) {
        let (k, v) = p.split_once('=')?;
        m.insert(unpct(k)?, unpct(v)?);
    }
    Some(m)
}

/// Checks `signature` of an initData string for `bot_id` against a web
/// app public key; the fields on success. What a bot's server does.
pub fn verify_init_data(init_data: &str, bot_id: &str, public: &[u8; 32]) -> Option<BTreeMap<String, String>> {
    let fields = parse_init_data(init_data)?;
    let sig = crate::util::unb64_url(fields.get("signature")?, "signature").ok()?;
    let sig = Signature::from_slice(&sig).ok()?;
    let key = VerifyingKey::from_bytes(public).ok()?;
    key.verify(check_string(bot_id, &fields).as_bytes(), &sig).ok()?;
    Some(fields)
}

// ---------------------------------------------------------------------------
// People's endpoints

/// `GET /v1/webapp/key` — the web app public key (hex, as the Bot API
/// documentation prints its keys). No sign-in.
pub async fn key(State(state): State<AppState>) -> ApiResult<Json<Value>> {
    let k = signing_key(&state.db).await?;
    Ok(Json(json!({ "key": hex::encode(k.verifying_key().as_bytes()), "alg": "ed25519" })))
}

fn human(d: &DeviceCtx) -> ApiResult<()> {
    d.refuse_bot()
}

async fn bot_of(state: &AppState, bot: &str) -> ApiResult<crate::bots::Bot> {
    platform_on(state).await?;
    check_id(bot, "bot id")?;
    load(&state.db, bot).await?.ok_or_else(|| ApiError::not_found("no such bot"))
}

#[derive(Deserialize, Default)]
pub struct UserClaim {
    #[serde(default)]
    pub first_name: String,
    #[serde(default)]
    pub last_name: Option<String>,
    #[serde(default)]
    pub username: Option<String>,
    #[serde(default)]
    pub language_code: Option<String>,
    #[serde(default)]
    pub photo_url: Option<String>,
}

#[derive(Deserialize)]
pub struct LaunchReq {
    pub bot: String,
    pub kind: String,
    #[serde(default)]
    pub chat_type: Option<String>,
    #[serde(default)]
    pub chat_instance: Option<String>,
    #[serde(default)]
    pub start_param: Option<String>,
    #[serde(default)]
    pub user: UserClaim,
    /// WebAppUser of the 1:1 partner (attachment menu) / WebAppChat, as the device knows them.
    #[serde(default)]
    pub receiver: Option<Value>,
    #[serde(default)]
    pub chat: Option<Value>,
    /// X25519 public key (base64) the bot's answers are sealed to.
    #[serde(default)]
    pub answer_key: Option<String>,
    #[serde(default)]
    pub join_query: Option<String>,
}
json_body!(LaunchReq, |_c| 16 * 1024);

fn short(s: &str, max: usize) -> String {
    s.chars().filter(|c| !c.is_control()).take(max).collect()
}

/// `POST /v1/webapp/launch` — signs the initData of one launch.
pub async fn launch(State(state): State<AppState>, req: Signed<LaunchReq>) -> ApiResult<Json<Value>> {
    human(&req.device)?;
    let r = &req.body;
    let b = bot_of(&state, &r.bot).await?;
    if !KINDS.contains(&r.kind.as_str()) {
        return Err(ApiError::bad_request("unknown launch kind"));
    }
    let me = &req.device.account_id;
    let now = now_secs();
    let with_query = QUERY_KINDS.contains(&r.kind.as_str());
    let answer_key = match &r.answer_key {
        Some(k) => {
            let k = unb64(k, "answer_key")?;
            if k.len() != 32 {
                return Err(ApiError::bad_request("answer_key is an X25519 public key (32 bytes)"));
            }
            Some(k)
        }
        None => None,
    };
    if with_query && answer_key.is_none() {
        return Err(ApiError::bad_request("this launch needs an answer_key"));
    }
    let chat_instance = r.chat_instance.as_deref().map(|c| short(c, 64)).unwrap_or_default();
    if !chat_instance.bytes().all(|c| c.is_ascii_alphanumeric() || c == b'-' || c == b'_') {
        return Err(ApiError::bad_request("chat_instance"));
    }
    let id = new_id();
    sqlx::query(
        "INSERT INTO webapp_launches (id, bot_account, user_account, device_id, kind, chat_instance, answer_key, with_query, created, expires) \
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
    )
    .bind(&id)
    .bind(&b.account)
    .bind(me)
    .bind(&req.device.device_id)
    .bind(&r.kind)
    .bind(&chat_instance)
    .bind(answer_key.as_deref())
    .bind(with_query)
    .bind(now)
    .bind(now + QUERY_TTL)
    .execute(&state.db)
    .await?;
    sqlx::query("DELETE FROM webapp_launches WHERE expires < ?").bind(now).execute(&state.db).await?;

    // WebAppUser (webapps "WebAppUser").
    let mut user = serde_json::Map::new();
    user.insert("id".into(), json!(me));
    user.insert("is_bot".into(), json!(false));
    user.insert("first_name".into(), json!(short(&r.user.first_name, 64)));
    if let Some(l) = r.user.last_name.as_deref().filter(|s| !s.is_empty()) {
        user.insert("last_name".into(), json!(short(l, 64)));
    }
    if let Some(u) = r.user.username.as_deref() {
        let n = u.trim().trim_start_matches('@').to_ascii_lowercase();
        let owner: Option<String> = sqlx::query_scalar("SELECT account_id FROM usernames WHERE hash = ?").bind(username_hash(&n).as_slice()).fetch_optional(&state.db).await?;
        if owner.as_deref() == Some(me.as_str()) {
            user.insert("username".into(), json!(n));
        }
    }
    if let Some(l) = r.user.language_code.as_deref().filter(|l| (2..=8).contains(&l.len()) && l.bytes().all(|c| c.is_ascii_alphanumeric() || c == b'-')) {
        user.insert("language_code".into(), json!(l));
    }
    let premium: Option<i64> = sqlx::query_scalar("SELECT until FROM premium WHERE account_id = ?").bind(me).fetch_optional(&state.db).await.unwrap_or(None);
    if premium.is_some_and(|u| u > now) {
        user.insert("is_premium".into(), json!(true));
    }
    let (write, _) = access_of(&state.db, me, &b.account).await?;
    if write {
        user.insert("allows_write_to_pm".into(), json!(true));
    }
    if let Some(p) = r.user.photo_url.as_deref().filter(|p| web_url(p)) {
        user.insert("photo_url".into(), json!(p));
    }

    let mut f = BTreeMap::new();
    f.insert("auth_date".to_string(), now.to_string());
    f.insert("user".to_string(), Value::Object(user).to_string());
    if with_query {
        f.insert("query_id".to_string(), id.clone());
    }
    if let Some(t) = r.chat_type.as_deref() {
        if !["sender", "private", "group", "supergroup", "channel"].contains(&t) {
            return Err(ApiError::bad_request("chat_type"));
        }
        f.insert("chat_type".into(), t.into());
    }
    if !chat_instance.is_empty() {
        f.insert("chat_instance".into(), chat_instance.clone());
    }
    if let Some(s) = r.start_param.as_deref().filter(|s| !s.is_empty()) {
        // startapp: up to 512 of A-Z, a-z, 0-9, _ and - (webapps "Direct link Mini Apps").
        if s.len() > 512 || !s.bytes().all(|c| c.is_ascii_alphanumeric() || c == b'_' || c == b'-') {
            return Err(ApiError::bad_request("start_param: up to 512 of A-Z, a-z, 0-9, _ and -"));
        }
        f.insert("start_param".into(), s.into());
    }
    for (k, v) in [("receiver", &r.receiver), ("chat", &r.chat)] {
        if let Some(v) = v.as_ref().filter(|v| v.is_object()) {
            let s = v.to_string();
            if s.len() > 2048 {
                return Err(ApiError::bad_request("receiver/chat too long"));
            }
            f.insert(k.into(), s);
        }
    }
    if let Some(q) = &r.join_query {
        let ok: Option<String> = sqlx::query_scalar("SELECT id FROM webapp_join_queries WHERE id = ? AND bot_account = ? AND user_account = ? AND result IS NULL AND expires >= ?")
            .bind(q)
            .bind(&b.account)
            .bind(me)
            .bind(now)
            .fetch_optional(&state.db)
            .await?;
        f.insert("chat_join_request_query_id".into(), ok.ok_or_else(|| ApiError::not_found("no such join request query"))?);
    }
    let init_data = sign_init_data(&signing_key(&state.db).await?, &b.account, &f);
    Ok(Json(json!({ "init_data": init_data, "launch_id": id, "query_id": with_query.then_some(&id), "auth_date": now, "expires": now + QUERY_TTL })))
}

/// `GET /v1/webapp/answers` — sealed answerWebAppQuery results for this
/// device; each is handed out once.
pub async fn answers(State(state): State<AppState>, req: Signed<NoBody>) -> ApiResult<Json<Value>> {
    human(&req.device)?;
    let rows = sqlx::query("DELETE FROM webapp_answers WHERE device_id = ? RETURNING query_id, bot_account, sealed").bind(&req.device.device_id).fetch_all(&state.db).await?;
    let mut out = Vec::new();
    for r in rows {
        out.push(json!({ "query_id": r.try_get::<String, _>("query_id")?, "bot": r.try_get::<String, _>("bot_account")?, "sealed": r.try_get::<String, _>("sealed")? }));
    }
    Ok(Json(json!({ "answers": out })))
}

/// `GET /v1/webapp/prepared/{bot}/{id}` — a prepared inline message for me.
pub async fn prepared(State(state): State<AppState>, Path((bot, id)): Path<(String, String)>, req: Signed<NoBody>) -> ApiResult<Json<Value>> {
    human(&req.device)?;
    let r = sqlx::query("SELECT launch_id, sealed, allow, expires FROM webapp_prepared WHERE id = ? AND bot_account = ? AND user_account = ? AND expires >= ?")
        .bind(&id)
        .bind(&bot)
        .bind(&req.device.account_id)
        .bind(now_secs())
        .fetch_optional(&state.db)
        .await?
        .ok_or_else(|| ApiError::not_found("MESSAGE_EXPIRED"))?;
    let allow: String = r.try_get("allow")?;
    Ok(Json(json!({
        "id": id,
        "launch_id": r.try_get::<String, _>("launch_id")?,
        "sealed": r.try_get::<String, _>("sealed")?,
        "allow": serde_json::from_str::<Value>(&allow).unwrap_or(json!({})),
        "expiration_date": r.try_get::<i64, _>("expires")?,
    })))
}

/// `GET /v1/webapp/button/{bot}/{id}` — a prepared keyboard button for me.
pub async fn button(State(state): State<AppState>, Path((bot, id)): Path<(String, String)>, req: Signed<NoBody>) -> ApiResult<Json<Value>> {
    human(&req.device)?;
    let b: String = sqlx::query_scalar("SELECT button FROM webapp_buttons WHERE id = ? AND bot_account = ? AND user_account = ? AND expires >= ?")
        .bind(&id)
        .bind(&bot)
        .bind(&req.device.account_id)
        .bind(now_secs())
        .fetch_optional(&state.db)
        .await?
        .ok_or_else(|| ApiError::not_found("UNKNOWN_BUTTON"))?;
    Ok(Json(json!({ "id": id, "button": serde_json::from_str::<Value>(&b).unwrap_or(Value::Null) })))
}

#[derive(Deserialize)]
pub struct StorageReq {
    /// "set", "get", "delete", "list".
    pub op: String,
    /// set: [{k, v}] (base64); get, delete: [{k}].
    #[serde(default)]
    pub items: Vec<StorageItem>,
}
#[derive(Deserialize)]
pub struct StorageItem {
    pub k: String,
    #[serde(default)]
    pub v: Option<String>,
}
json_body!(StorageReq, |_c| 1024 * 1024);

/// `POST /v1/webapp/storage/{bot}` — CloudStorage (opaque items).
pub async fn storage(State(state): State<AppState>, Path(bot): Path<String>, req: Signed<StorageReq>) -> ApiResult<Json<Value>> {
    human(&req.device)?;
    let b = bot_of(&state, &bot).await?;
    let me = &req.device.account_id;
    let key_of = |it: &StorageItem| -> ApiResult<Vec<u8>> {
        let k = unb64(&it.k, "k")?;
        if k.len() != 32 {
            return Err(ApiError::bad_request("k is 32 bytes"));
        }
        Ok(k)
    };
    match req.body.op.as_str() {
        "set" => {
            let mut tx = state.db.begin().await?;
            for it in &req.body.items {
                let k = key_of(it)?;
                let v = unb64(it.v.as_deref().ok_or_else(|| ApiError::bad_request("v is required"))?, "v")?;
                if v.len() > MAX_CLOUD_VALUE {
                    return Err(ApiError::bad_request("VALUE_INVALID"));
                }
                sqlx::query("INSERT INTO webapp_storage (user_account, bot_account, k, v) VALUES (?, ?, ?, ?) ON CONFLICT (user_account, bot_account, k) DO UPDATE SET v = excluded.v")
                    .bind(me)
                    .bind(&b.account)
                    .bind(&k)
                    .bind(&v)
                    .execute(&mut *tx)
                    .await?;
            }
            let n: i64 = sqlx::query_scalar("SELECT COUNT(*) FROM webapp_storage WHERE user_account = ? AND bot_account = ?").bind(me).bind(&b.account).fetch_one(&mut *tx).await?;
            if n > MAX_CLOUD_KEYS {
                return Err(ApiError::limit_exceeded("STORAGE_KEY_LIMIT: 1024 keys per bot"));
            }
            tx.commit().await?;
            Ok(Json(json!({ "ok": true })))
        }
        "get" => {
            let mut out = Vec::new();
            for it in &req.body.items {
                let k = key_of(it)?;
                let v: Option<Vec<u8>> = sqlx::query_scalar("SELECT v FROM webapp_storage WHERE user_account = ? AND bot_account = ? AND k = ?").bind(me).bind(&b.account).bind(&k).fetch_optional(&state.db).await?;
                out.push(json!({ "k": it.k, "v": v.map(|v| b64(&v)) }));
            }
            Ok(Json(json!({ "items": out })))
        }
        "delete" => {
            for it in &req.body.items {
                let k = key_of(it)?;
                sqlx::query("DELETE FROM webapp_storage WHERE user_account = ? AND bot_account = ? AND k = ?").bind(me).bind(&b.account).bind(&k).execute(&state.db).await?;
            }
            Ok(Json(json!({ "ok": true })))
        }
        "list" => {
            let rows = sqlx::query("SELECT k, v FROM webapp_storage WHERE user_account = ? AND bot_account = ? ORDER BY k").bind(me).bind(&b.account).fetch_all(&state.db).await?;
            let mut out = Vec::new();
            for r in rows {
                out.push(json!({ "k": b64(&r.try_get::<Vec<u8>, _>("k")?), "v": b64(&r.try_get::<Vec<u8>, _>("v")?) }));
            }
            Ok(Json(json!({ "items": out })))
        }
        _ => Err(ApiError::bad_request("op is set, get, delete or list")),
    }
}

async fn access_of(db: &SqlitePool, user: &str, bot: &str) -> Result<(bool, bool), sqlx::Error> {
    let r = sqlx::query("SELECT write_access, emoji_status FROM webapp_access WHERE user_account = ? AND bot_account = ?").bind(user).bind(bot).fetch_optional(db).await?;
    Ok(match r {
        Some(r) => (r.try_get::<bool, _>("write_access")?, r.try_get::<bool, _>("emoji_status")?),
        None => (false, false),
    })
}

#[derive(Deserialize)]
pub struct AccessReq {
    #[serde(default)]
    pub write: Option<bool>,
    #[serde(default)]
    pub emoji: Option<bool>,
}
json_body!(AccessReq, |_c| 256);

/// `POST /v1/webapp/access/{bot}` — what I allow this bot (requestWriteAccess,
/// requestEmojiStatusAccess; revoked from the bot's profile). Answers the
/// current state; an empty body only reads it.
pub async fn access(State(state): State<AppState>, Path(bot): Path<String>, req: Signed<AccessReq>) -> ApiResult<Json<Value>> {
    human(&req.device)?;
    let b = bot_of(&state, &bot).await?;
    let me = &req.device.account_id;
    let (mut w, mut e) = access_of(&state.db, me, &b.account).await?;
    if req.body.write.is_some() || req.body.emoji.is_some() {
        w = req.body.write.unwrap_or(w);
        e = req.body.emoji.unwrap_or(e);
        sqlx::query("INSERT INTO webapp_access (user_account, bot_account, write_access, emoji_status) VALUES (?, ?, ?, ?) \
                     ON CONFLICT (user_account, bot_account) DO UPDATE SET write_access = excluded.write_access, emoji_status = excluded.emoji_status")
            .bind(me)
            .bind(&b.account)
            .bind(w)
            .bind(e)
            .execute(&state.db)
            .await?;
        if w {
            // requestWriteAccess allowed: the bot may start a chat with me
            // (as if I had contacted it).
            crate::bots::note_contact(&state.db, &b.account, me).await?;
        }
    }
    Ok(Json(json!({ "write": w, "emoji": e })))
}

/// `GET /v1/webapp/join_requests` — mini apps bots ask me to open for my
/// join requests (sendChatJoinRequestWebApp).
pub async fn join_requests(State(state): State<AppState>, req: Signed<NoBody>) -> ApiResult<Json<Value>> {
    human(&req.device)?;
    let rows = sqlx::query("SELECT id, bot_account, chat, url FROM webapp_join_queries WHERE user_account = ? AND url IS NOT NULL AND result IS NULL AND expires >= ? ORDER BY created")
        .bind(&req.device.account_id)
        .bind(now_secs())
        .fetch_all(&state.db)
        .await?;
    let mut out = Vec::new();
    for r in rows {
        out.push(json!({ "query_id": r.try_get::<String, _>("id")?, "bot": r.try_get::<String, _>("bot_account")?, "chat": r.try_get::<String, _>("chat")?, "url": r.try_get::<String, _>("url")? }));
    }
    Ok(Json(json!({ "queries": out })))
}

// ---------------------------------------------------------------------------
// The bot's gateway device

async fn own_bot(state: &AppState, d: &DeviceCtx) -> ApiResult<String> {
    platform_on(state).await?;
    d.bot.clone().ok_or_else(|| ApiError::forbidden("ONLY_BOTS", "only a bot's gateway device can do this"))
}

#[derive(Deserialize)]
pub struct QueryReq {
    pub query_id: String,
    #[serde(default)]
    pub sealed: Option<String>,
}
json_body!(QueryReq, |_c| MAX_SEALED + 1024);

/// `POST /v1/bots/gateway/webapp/query` — the key to seal an answer to.
pub async fn gw_query(State(state): State<AppState>, req: Signed<QueryReq>) -> ApiResult<Json<Value>> {
    let bot = own_bot(&state, &req.device).await?;
    let r = sqlx::query("SELECT user_account, answer_key, kind, expires FROM webapp_launches WHERE id = ? AND bot_account = ? AND with_query = 1 AND answered = 0 AND expires >= ?")
        .bind(&req.body.query_id)
        .bind(&bot)
        .bind(now_secs())
        .fetch_optional(&state.db)
        .await?
        .ok_or_else(|| ApiError::bad_request("QUERY_ID_INVALID"))?;
    let key: Vec<u8> = r.try_get("answer_key")?;
    Ok(Json(json!({ "user_id": r.try_get::<String, _>("user_account")?, "answer_key": b64(&key), "kind": r.try_get::<String, _>("kind")?, "expires": r.try_get::<i64, _>("expires")? })))
}

/// `POST /v1/bots/gateway/webapp/answer` — answerWebAppQuery: keeps the
/// sealed result for the launching device; once per query.
pub async fn gw_answer(State(state): State<AppState>, req: Signed<QueryReq>) -> ApiResult<Json<Value>> {
    let bot = own_bot(&state, &req.device).await?;
    let sealed = req.body.sealed.as_deref().ok_or_else(|| ApiError::bad_request("sealed is required"))?;
    if sealed.len() > MAX_SEALED || unb64(sealed, "sealed").is_err() {
        return Err(ApiError::bad_request("sealed"));
    }
    let mut tx = state.db.begin().await?;
    let device: Option<String> = sqlx::query_scalar("UPDATE webapp_launches SET answered = 1 WHERE id = ? AND bot_account = ? AND with_query = 1 AND answered = 0 AND expires >= ? RETURNING device_id")
        .bind(&req.body.query_id)
        .bind(&bot)
        .bind(now_secs())
        .fetch_optional(&mut *tx)
        .await?;
    let device = device.ok_or_else(|| ApiError::bad_request("QUERY_ID_INVALID"))?;
    sqlx::query("INSERT INTO webapp_answers (query_id, device_id, bot_account, sealed, created) VALUES (?, ?, ?, ?, ?)")
        .bind(&req.body.query_id)
        .bind(&device)
        .bind(&bot)
        .bind(sealed)
        .bind(now_secs())
        .execute(&mut *tx)
        .await?;
    tx.commit().await?;
    state.wake(&device);
    Ok(Json(json!({})))
}

#[derive(Deserialize)]
pub struct UserReq {
    pub user_id: String,
    #[serde(default)]
    pub launch_id: Option<String>,
    #[serde(default)]
    pub sealed: Option<String>,
    #[serde(default)]
    pub allow: Option<Value>,
    #[serde(default)]
    pub button: Option<Value>,
}
json_body!(UserReq, |_c| MAX_SEALED + 8 * 1024);

/// `POST /v1/bots/gateway/webapp/prepared_key` — the answer key of the
/// person's latest live launch of this bot's mini app.
pub async fn gw_prepared_key(State(state): State<AppState>, req: Signed<UserReq>) -> ApiResult<Json<Value>> {
    let bot = own_bot(&state, &req.device).await?;
    let r = sqlx::query("SELECT id, answer_key, expires FROM webapp_launches WHERE bot_account = ? AND user_account = ? AND answer_key IS NOT NULL AND expires >= ? ORDER BY created DESC LIMIT 1")
        .bind(&bot)
        .bind(&req.body.user_id)
        .bind(now_secs())
        .fetch_optional(&state.db)
        .await?
        .ok_or_else(|| ApiError::bad_request("USER_NOT_IN_MINI_APP: the user has no open mini app of this bot"))?;
    let key: Vec<u8> = r.try_get("answer_key")?;
    Ok(Json(json!({ "launch_id": r.try_get::<String, _>("id")?, "answer_key": b64(&key), "expires": r.try_get::<i64, _>("expires")? })))
}

/// `POST /v1/bots/gateway/webapp/prepared` — savePreparedInlineMessage.
pub async fn gw_prepared(State(state): State<AppState>, req: Signed<UserReq>) -> ApiResult<Json<Value>> {
    let bot = own_bot(&state, &req.device).await?;
    let r = &req.body;
    let sealed = r.sealed.as_deref().ok_or_else(|| ApiError::bad_request("sealed is required"))?;
    if sealed.len() > MAX_SEALED || unb64(sealed, "sealed").is_err() {
        return Err(ApiError::bad_request("sealed"));
    }
    let launch = r.launch_id.as_deref().ok_or_else(|| ApiError::bad_request("launch_id is required"))?;
    let exp: i64 = sqlx::query_scalar("SELECT expires FROM webapp_launches WHERE id = ? AND bot_account = ? AND user_account = ? AND expires >= ?")
        .bind(launch)
        .bind(&bot)
        .bind(&r.user_id)
        .bind(now_secs())
        .fetch_optional(&state.db)
        .await?
        .ok_or_else(|| ApiError::bad_request("USER_NOT_IN_MINI_APP"))?;
    let allow = r.allow.clone().unwrap_or(json!({}));
    let id = new_id();
    let expires = exp.min(now_secs() + PREPARED_TTL);
    sqlx::query("INSERT INTO webapp_prepared (id, bot_account, user_account, launch_id, sealed, allow, expires) VALUES (?, ?, ?, ?, ?, ?, ?)")
        .bind(&id)
        .bind(&bot)
        .bind(&r.user_id)
        .bind(launch)
        .bind(sealed)
        .bind(allow.to_string())
        .bind(expires)
        .execute(&state.db)
        .await?;
    sqlx::query("DELETE FROM webapp_prepared WHERE expires < ?").bind(now_secs()).execute(&state.db).await?;
    Ok(Json(json!({ "id": id, "expiration_date": expires })))
}

/// `POST /v1/bots/gateway/webapp/button` — savePreparedKeyboardButton.
pub async fn gw_button(State(state): State<AppState>, req: Signed<UserReq>) -> ApiResult<Json<Value>> {
    let bot = own_bot(&state, &req.device).await?;
    let r = &req.body;
    check_id(&r.user_id, "user_id")?;
    let b = r.button.clone().ok_or_else(|| ApiError::bad_request("button is required"))?;
    if !["request_users", "request_chat", "request_managed_bot"].iter().any(|k| b.get(*k).is_some_and(Value::is_object)) {
        return Err(ApiError::bad_request("the button must be of the type request_users, request_chat or request_managed_bot"));
    }
    let id = new_id();
    sqlx::query("INSERT INTO webapp_buttons (id, bot_account, user_account, button, expires) VALUES (?, ?, ?, ?, ?)")
        .bind(&id)
        .bind(&bot)
        .bind(&r.user_id)
        .bind(b.to_string())
        .bind(now_secs() + PREPARED_TTL)
        .execute(&state.db)
        .await?;
    Ok(Json(json!({ "id": id })))
}

/// `POST /v1/bots/gateway/webapp/emoji_access` — may the bot set this
/// person's emoji status (setUserEmojiStatus)?
pub async fn gw_emoji_access(State(state): State<AppState>, req: Signed<UserReq>) -> ApiResult<Json<Value>> {
    let bot = own_bot(&state, &req.device).await?;
    let (_, e) = access_of(&state.db, &req.body.user_id, &bot).await?;
    Ok(Json(json!({ "allowed": e })))
}

#[derive(Deserialize)]
pub struct JoinReq {
    #[serde(default)]
    pub chat: Option<String>,
    #[serde(default)]
    pub user_id: Option<String>,
    #[serde(default)]
    pub query_id: Option<String>,
    #[serde(default)]
    pub url: Option<String>,
    #[serde(default)]
    pub result: Option<String>,
}
json_body!(JoinReq, |_c| 4096);

/// `POST /v1/bots/gateway/webapp/join_query` — a join request reached the
/// bot: registers its query id (ChatJoinRequest.query_id).
pub async fn gw_join_query(State(state): State<AppState>, req: Signed<JoinReq>) -> ApiResult<Json<Value>> {
    let bot = own_bot(&state, &req.device).await?;
    let chat = req.body.chat.as_deref().filter(|c| crate::bot_api::chat_ok(c)).ok_or_else(|| ApiError::bad_request("chat"))?;
    let user = req.body.user_id.as_deref().ok_or_else(|| ApiError::bad_request("user_id"))?;
    check_id(user, "user_id")?;
    // Only for a group the bot's device is in.
    let member = sqlx::query("SELECT 1 FROM group_devices WHERE group_id = ? AND device_id = ?")
        .bind(hex::decode(chat).map_err(|_| ApiError::bad_request("chat"))?)
        .bind(&req.device.device_id)
        .fetch_optional(&state.db)
        .await?;
    if member.is_none() {
        return Err(ApiError::bad_request("chat not found"));
    }
    let id = new_id();
    let now = now_secs();
    sqlx::query("INSERT INTO webapp_join_queries (id, bot_account, chat, user_account, created, expires) VALUES (?, ?, ?, ?, ?, ?)")
        .bind(&id)
        .bind(&bot)
        .bind(chat.to_ascii_lowercase())
        .bind(user)
        .bind(now)
        .bind(now + JOIN_TTL)
        .execute(&state.db)
        .await?;
    sqlx::query("DELETE FROM webapp_join_queries WHERE expires < ?").bind(now).execute(&state.db).await?;
    Ok(Json(json!({ "query_id": id })))
}

/// `POST /v1/bots/gateway/webapp/join_webapp` — sendChatJoinRequestWebApp.
pub async fn gw_join_webapp(State(state): State<AppState>, req: Signed<JoinReq>) -> ApiResult<Json<Value>> {
    let bot = own_bot(&state, &req.device).await?;
    let url = req.body.url.as_deref().filter(|u| web_url(u)).ok_or_else(|| ApiError::bad_request("web_app_url must be an HTTPS URL"))?;
    let q = req.body.query_id.as_deref().ok_or_else(|| ApiError::bad_request("chat_join_request_query_id"))?;
    let r = sqlx::query("UPDATE webapp_join_queries SET url = ? WHERE id = ? AND bot_account = ? AND result IS NULL AND expires >= ? RETURNING user_account")
        .bind(url)
        .bind(q)
        .bind(&bot)
        .bind(now_secs())
        .fetch_optional(&state.db)
        .await?
        .ok_or_else(|| ApiError::bad_request("QUERY_ID_INVALID"))?;
    let user: String = r.try_get("user_account")?;
    for d in sqlx::query_scalar::<_, String>("SELECT id FROM devices WHERE account_id = ?").bind(&user).fetch_all(&state.db).await? {
        state.wake(&d);
    }
    Ok(Json(json!(true)))
}

/// `POST /v1/bots/gateway/webapp/join_answer` — answerChatJoinRequestQuery:
/// records the result once; the gateway approves or declines in the group.
pub async fn gw_join_answer(State(state): State<AppState>, req: Signed<JoinReq>) -> ApiResult<Json<Value>> {
    let bot = own_bot(&state, &req.device).await?;
    let result = req.body.result.as_deref().filter(|r| ["approve", "decline", "queue"].contains(r)).ok_or_else(|| ApiError::bad_request("result must be approve, decline or queue"))?;
    let q = req.body.query_id.as_deref().ok_or_else(|| ApiError::bad_request("chat_join_request_query_id"))?;
    let r = sqlx::query("UPDATE webapp_join_queries SET result = ? WHERE id = ? AND bot_account = ? AND result IS NULL AND expires >= ? RETURNING chat, user_account")
        .bind(result)
        .bind(q)
        .bind(&bot)
        .bind(now_secs())
        .fetch_optional(&state.db)
        .await?
        .ok_or_else(|| ApiError::bad_request("QUERY_ID_INVALID"))?;
    Ok(Json(json!({ "chat": r.try_get::<String, _>("chat")?, "user_id": r.try_get::<String, _>("user_account")?, "result": result })))
}

/// The mini app routes (merged into the server's router).
pub fn routes() -> axum::Router<AppState> {
    use axum::routing::{get, post};
    axum::Router::new()
        .route("/v1/webapp/key", get(key))
        .route("/v1/webapp/launch", post(launch))
        .route("/v1/webapp/answers", get(answers))
        .route("/v1/webapp/prepared/{bot}/{id}", get(prepared))
        .route("/v1/webapp/button/{bot}/{id}", get(button))
        .route("/v1/webapp/storage/{bot}", post(storage))
        .route("/v1/webapp/access/{bot}", post(access))
        .route("/v1/webapp/join_requests", get(join_requests))
        .route("/v1/bots/gateway/webapp/query", post(gw_query))
        .route("/v1/bots/gateway/webapp/answer", post(gw_answer))
        .route("/v1/bots/gateway/webapp/prepared_key", post(gw_prepared_key))
        .route("/v1/bots/gateway/webapp/prepared", post(gw_prepared))
        .route("/v1/bots/gateway/webapp/button", post(gw_button))
        .route("/v1/bots/gateway/webapp/emoji_access", post(gw_emoji_access))
        .route("/v1/bots/gateway/webapp/join_query", post(gw_join_query))
        .route("/v1/bots/gateway/webapp/join_webapp", post(gw_join_webapp))
        .route("/v1/bots/gateway/webapp/join_answer", post(gw_join_answer))
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Test vectors: a fixed key (seed 0x01..0x20) signs fixed fields; the
    /// string, check string and signature are pinned, so bots' validators in
    /// any language can be checked against them (docs/BOTFATHER_SPEC.md 7.3).
    #[test]
    fn init_data_signature_vectors() {
        let seed: [u8; 32] = core::array::from_fn(|i| i as u8 + 1);
        let key = SigningKey::from_bytes(&seed);
        let public = key.verifying_key().to_bytes();
        let mut f = BTreeMap::new();
        f.insert("auth_date".to_string(), "1700000000".to_string());
        f.insert("query_id".to_string(), "AAAAAAAAAAAAAAAAAAAAAA".to_string());
        f.insert("user".to_string(), r#"{"id":"BBBBBBBBBBBBBBBBBBBBBB","is_bot":false,"first_name":"Alice"}"#.to_string());
        let bot = "CCCCCCCCCCCCCCCCCCCCCC";
        assert_eq!(
            check_string(bot, &f),
            "CCCCCCCCCCCCCCCCCCCCCC:WebAppData\nauth_date=1700000000\nquery_id=AAAAAAAAAAAAAAAAAAAAAA\nuser={\"id\":\"BBBBBBBBBBBBBBBBBBBBBB\",\"is_bot\":false,\"first_name\":\"Alice\"}"
        );
        let s = sign_init_data(&key, bot, &f);
        println!("public {}\ninit_data {s}", hex::encode(public));
        assert!(s.starts_with("auth_date=1700000000&query_id=AAAAAAAAAAAAAAAAAAAAAA&user=%7B%22id%22%3A%22BBBBBBBBBBBBBBBBBBBBBB%22%2C%22is_bot%22%3Afalse%2C%22first_name%22%3A%22Alice%22%7D&signature="));
        assert_eq!(s, VECTOR_INIT_DATA);
        assert_eq!(hex::encode(public), VECTOR_PUBLIC);
        let back = verify_init_data(&s, bot, &public).expect("verifies");
        assert_eq!(back, { let mut b = f.clone(); b.insert("signature".into(), s.rsplit_once("signature=").unwrap().1.into()); b });
        // Another bot, another field value, a field added, a cut signature: refused.
        assert!(verify_init_data(&s, "DDDDDDDDDDDDDDDDDDDDDD", &public).is_none());
        assert!(verify_init_data(&s.replace("1700000000", "1700000001"), bot, &public).is_none());
        assert!(verify_init_data(&format!("start_param=x&{s}"), bot, &public).is_none());
        assert!(verify_init_data(&s[..s.len() - 2], bot, &public).is_none());
        // A hash field (token HMAC) is ignored by this check, as documented.
        assert!(verify_init_data(&format!("hash=00&{s}"), bot, &public).is_some());
        assert_eq!(unpct(&pct("a b/é?&=")).as_deref(), Some("a b/é?&="));
    }

    /// Checked independently with Node.js `crypto.verify` (Ed25519) and `URLSearchParams`.
    const VECTOR_PUBLIC: &str = "79b5562e8fe654f94078b112e8a98ba7901f853ae695bed7e0e3910bad049664";
    const VECTOR_INIT_DATA: &str = "auth_date=1700000000&query_id=AAAAAAAAAAAAAAAAAAAAAA&user=%7B%22id%22%3A%22BBBBBBBBBBBBBBBBBBBBBB%22%2C%22is_bot%22%3Afalse%2C%22first_name%22%3A%22Alice%22%7D&signature=6-V610tMxbuh3w6OUPis_JwQYDdJMgeWnhEmFGuCMv-46rkcDVzpES1kLfg1NHvn3VF7Rbh7wnfCtgF8ZJ3xDw";
}
