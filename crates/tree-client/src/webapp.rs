//! Mini apps (docs/BOTFATHER_SPEC.md 3, 7): what a person's device and a
//! bot's gateway device need from the engine. The app draws the sheet and
//! runs the page (apps/shared `webapp/`); this module talks to the server
//! (`crates/tree-server/src/webapp.rs`) and through MLS.
//!
//! * **Launch** ([`Session::webapp_launch`]): the server signs the initData
//!   (Ed25519 with its own key, never the bot token). For a launch the bot
//!   may answer (inline button, menu button, attachment menu) the device
//!   makes an X25519 key pair; the bot's answers are sealed to it with HPKE
//!   (RFC 9180, base mode) so the server only stores ciphertext.
//! * **Answers** ([`Session::webapp_answers`]): `answerWebAppQuery` results
//!   come back sealed; the device opens them and sends the message itself
//!   through MLS, marked "via @bot" ([`WebAppMsg::ViaText`]).
//! * **sendData** ([`Session::webapp_send_data`]): a `web_app_data` service
//!   message to the bot in the 1:1 chat ([`WebAppMsg::Data`]).
//! * **CloudStorage**: on the server as opaque items: an HMAC of the key and
//!   the AES-256-GCM sealed key and value, under a random key kept in the
//!   encrypted profile and synced only to the account's own devices.
//! * **DeviceStorage / SecureStorage**: in this device's encrypted profile,
//!   one namespace per bot (reference `BotStorage.java`: 5 MB, 10 keys secure).
//! * `chat_instance`: a hash of the group id and the bot's account, the
//!   same for every member and not the MLS group id. (The server, which
//!   knows group ids, could compute it; a bot outside the chat cannot.
//!   보안 검토 필요.)

use hmac::{Hmac, Mac};
use hpke_rs::hpke_types::{AeadAlgorithm, KdfAlgorithm, KemAlgorithm};
use hpke_rs::rustcrypto::HpkeRustCrypto;
use hpke_rs::{Hpke, HpkePublicKey, Mode};
use reqwest::Method;
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use sha2::{Digest, Sha256};
use zeroize::Zeroizing;

use crate::api::{b64, unb64};
use crate::payload::Payload;
use crate::{Error, Event, Session};

/// The HPKE `info` of sealed answers and prepared messages; the launch id
/// is the additional data.
const INFO: &[u8] = b"tree/webapp/answer/v1";
/// App data: one launch's key (`webapp/launch/<id>`), the CloudStorage key.
const LAUNCH: &str = "webapp/launch/";
pub(crate) const CLOUD_KEY: &str = "webapp/cloud_key";
const DEVICE: &str = "webapp/dev/";
const SECURE: &str = "webapp/sec/";
const EMOJI_ACCESS: &str = "webapp/emoji/";
/// DeviceStorage and SecureStorage limits (reference `BotStorage.java:270`,
/// `:283`): 5 MB per bot; at most 10 secure keys.
pub const DEVICE_STORAGE_MAX: usize = 5 * 1024 * 1024;
pub const SECURE_STORAGE_MAX_KEYS: usize = 10;
/// CloudStorage key: 1-128 of A-Z, a-z, 0-9, _ and -; value up to 4096
/// characters (webapps "CloudStorage").
pub const CLOUD_KEY_MAX: usize = 128;
pub const CLOUD_VALUE_MAX: usize = 4096;
/// sendData: up to 4096 bytes (webapps "sendData").
pub const SEND_DATA_MAX: usize = 4096;

/// What travels through MLS for mini apps (`Payload::WebApp`).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "w", rename_all = "snake_case")]
pub enum WebAppMsg {
    /// `WebApp.sendData` from a keyboard button's mini app: the bot gets a
    /// `web_app_data` service message (Bot API WebAppData). Person to bot.
    Data { data: String, button_text: String },
    /// A message the person sends from a bot's answer (answerWebAppQuery,
    /// shareMessage): shown with "via @bot".
    ViaText { id: String, text: String, via: String },
    /// setUserEmojiStatus: the bot asks the person's devices to set this
    /// emoji status (none: remove); applied only where the person allowed
    /// the bot (requestEmojiStatusAccess). Bot to person.
    EmojiStatus {
        #[serde(default, skip_serializing_if = "Option::is_none")]
        emoji: Option<String>,
        #[serde(default)]
        until: i64,
    },
    /// requestChat / a request_users or request_chat button: what the person
    /// chose, for the bot (Bot API UsersShared / ChatShared).
    Shared {
        request_id: String,
        #[serde(default, skip_serializing_if = "Vec::is_empty")]
        users: Vec<Value>,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        chat: Option<Value>,
    },
    /// requestWriteAccess allowed (Bot API WriteAccessAllowed).
    WriteAllowed {
        #[serde(default)]
        from_request: bool,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        web_app_name: Option<String>,
    },
}

/// What the device keeps of one launch.
#[derive(Debug, Clone, Serialize, Deserialize)]
struct LaunchKey {
    seed: String,
    bot: String,
    #[serde(default)]
    group: Option<String>,
    expires: i64,
}

/// A signed launch.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct WebAppLaunch {
    /// The `tgWebAppData` string (initData) for the page.
    pub init_data: String,
    pub launch_id: String,
    /// Present when the bot may answer (answerWebAppQuery).
    pub query_id: Option<String>,
    pub chat_type: Option<String>,
    pub chat_instance: Option<String>,
}

/// What the app asks a launch for.
#[derive(Debug, Clone, Default)]
pub struct LaunchRequest {
    /// The bot's account id.
    pub bot: String,
    /// `main`, `keyboard`, `inline_button`, `menu`, `inline_mode`, `direct`,
    /// `attach`, `join_request`, `settings`.
    pub kind: String,
    /// The chat it was opened from, if any.
    pub group: Option<Vec<u8>>,
    pub start_param: Option<String>,
    pub first_name: String,
    pub last_name: Option<String>,
    pub username: Option<String>,
    pub language_code: Option<String>,
    pub join_query: Option<String>,
}

/// A bot's answer to one of this device's launches.
#[derive(Debug, Clone, PartialEq)]
pub struct WebAppAnswer {
    pub query_id: String,
    pub bot: String,
    /// The chat it was launched from.
    pub group: Option<Vec<u8>>,
    /// The InlineQueryResult.
    pub result: Value,
}

fn hpke() -> Hpke<HpkeRustCrypto> {
    Hpke::new(Mode::Base, KemAlgorithm::DhKem25519, KdfAlgorithm::HkdfSha256, AeadAlgorithm::ChaCha20Poly1305)
}

fn random<const N: usize>() -> [u8; N] {
    let mut b = [0u8; N];
    getrandom::getrandom(&mut b).expect("operating system random number generator failed");
    b
}

/// The X25519 public key of a launch key seed (RFC 9180 DeriveKeyPair).
pub fn launch_public(seed: &[u8; 32]) -> [u8; 32] {
    let pair = hpke().derive_key_pair(seed).expect("X25519 key derivation does not fail");
    pair.public_key().as_slice().try_into().expect("X25519 public keys are 32 bytes")
}

/// Seals `plaintext` to a launch key (what the gateway does): `enc || ct`.
pub fn seal_to_launch(public: &[u8], launch_id: &str, plaintext: &[u8]) -> Result<Vec<u8>, Error> {
    if public.len() != 32 {
        return Err(Error::Protocol("a launch key is 32 bytes".into()));
    }
    let (enc, ct) = hpke()
        .seal(&HpkePublicKey::new(public.to_vec()), INFO, launch_id.as_bytes(), plaintext, None, None, None)
        .map_err(|e| Error::Protocol(format!("seal: {e:?}")))?;
    let mut out = enc;
    out.extend_from_slice(&ct);
    Ok(out)
}

/// Opens what [`seal_to_launch`] made.
pub fn open_with_launch(seed: &[u8; 32], launch_id: &str, sealed: &[u8]) -> Result<Vec<u8>, Error> {
    if sealed.len() < 32 {
        return Err(Error::Protocol("sealed answer too short".into()));
    }
    let pair = hpke().derive_key_pair(seed).map_err(|_| Error::Protocol("key".into()))?;
    hpke()
        .open(&sealed[..32], pair.private_key(), INFO, launch_id.as_bytes(), &sealed[32..], None, None, None)
        .map_err(|_| Error::Protocol("the sealed answer does not open".into()))
}

/// `chat_instance` for a chat and a bot (see the module comment).
pub fn chat_instance(gid: &[u8], bot: &str) -> String {
    let d = Sha256::new().chain_update(b"tree/webapp/chat_instance/v1").chain_update((gid.len() as u32).to_be_bytes()).chain_update(gid).chain_update(bot.as_bytes()).finalize();
    hex::encode(&d[..16])
}

/// A CloudStorage key (webapps: 1-128 of A-Z, a-z, 0-9, _ and -).
pub fn cloud_key_ok(k: &str) -> bool {
    (1..=CLOUD_KEY_MAX).contains(&k.len()) && k.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'_' || b == b'-')
}

/// The text a message made from an InlineQueryResult shows
/// (InputTextMessageContent.message_text; else the caption or title and
/// the result's link, as the inline result would show it).
pub fn result_text(r: &Value) -> Option<String> {
    if let Some(t) = r["input_message_content"]["message_text"].as_str().filter(|t| !t.is_empty()) {
        return Some(t.to_string());
    }
    let first = |ks: &[&str]| ks.iter().find_map(|k| r[*k].as_str().filter(|s| !s.is_empty()).map(str::to_string));
    let head = first(&["caption", "title", "description"]);
    let link = first(&["url", "photo_url", "gif_url", "mpeg4_url", "video_url", "audio_url", "voice_url", "document_url"]);
    match (head, link) {
        (Some(h), Some(l)) => Some(format!("{h}\n{l}")),
        (Some(h), None) => Some(h),
        (None, Some(l)) => Some(l),
        (None, None) => None,
    }
}

impl Session {
    fn launch_key(&self, id: &str) -> Result<Option<LaunchKey>, Error> {
        self.app_get(&format!("{LAUNCH}{id}"))
    }

    fn prune_launches(&self) -> Result<(), Error> {
        let now = crate::messages::now();
        for k in self.client.app_data_keys(LAUNCH)? {
            let old = self.client.app_data(&k)?.and_then(|v| serde_json::from_slice::<LaunchKey>(&v).ok()).is_none_or(|l| l.expires < now);
            if old {
                self.client.set_app_data(&k, None)?;
            }
        }
        Ok(())
    }

    /// The server's web app public key (Ed25519, 32 bytes): what bots check
    /// initData `signature` with.
    pub fn webapp_public_key(&self) -> Result<[u8; 32], Error> {
        let v = self.api.bots(&self.creds, Method::GET, "/v1/webapp/key", None)?;
        let k = hex::decode(v["key"].as_str().unwrap_or("")).map_err(|_| Error::Protocol("web app key".into()))?;
        k.try_into().map_err(|_| Error::Protocol("web app key".into()))
    }

    /// The chat's `chat_type` for initData: `private` for 1:1, `channel`,
    /// else `supergroup` (Secretgram groups have the supergroup features).
    fn chat_type_of(&mut self, gid: &[u8]) -> Result<String, Error> {
        if self.is_channel(gid)? {
            return Ok("channel".into());
        }
        Ok(if self.group(gid)?.members().len() <= 2 { "private".into() } else { "supergroup".into() })
    }

    /// Asks the server to sign a launch (see the module comment).
    pub fn webapp_launch(&mut self, r: &LaunchRequest) -> Result<WebAppLaunch, Error> {
        let with_query = matches!(r.kind.as_str(), "inline_button" | "menu" | "attach");
        let seed = Zeroizing::new(random::<32>());
        let (chat_type, instance) = match &r.group {
            Some(g) => (Some(self.chat_type_of(g)?), Some(chat_instance(g, &r.bot))),
            None if r.kind == "direct" || r.kind == "main" => (Some("sender".to_string()), None),
            None => (None, None),
        };
        let mut body = json!({
            "bot": r.bot,
            "kind": r.kind,
            "user": { "first_name": r.first_name, "last_name": r.last_name, "username": r.username, "language_code": r.language_code },
            "answer_key": b64(&launch_public(&seed)),
        });
        if let Some(t) = &chat_type {
            body["chat_type"] = json!(t);
        }
        if let Some(i) = &instance {
            body["chat_instance"] = json!(i);
        }
        if let Some(s) = r.start_param.as_deref().filter(|s| !s.is_empty()) {
            body["start_param"] = json!(s);
        }
        if let Some(q) = &r.join_query {
            body["join_query"] = json!(q);
        }
        let v = self.api.bots(&self.creds, Method::POST, "/v1/webapp/launch", Some(&body))?;
        let launch_id = v["launch_id"].as_str().unwrap_or("").to_string();
        let expires = v["expires"].as_i64().unwrap_or(0);
        self.prune_launches()?;
        let key = LaunchKey { seed: b64(&seed[..]), bot: r.bot.clone(), group: r.group.as_ref().map(hex::encode), expires };
        self.app_put(&format!("{LAUNCH}{launch_id}"), Some(&key))?;
        Ok(WebAppLaunch {
            init_data: v["init_data"].as_str().unwrap_or("").to_string(),
            launch_id,
            query_id: if with_query { v["query_id"].as_str().map(str::to_string) } else { None },
            chat_type,
            chat_instance: instance,
        })
    }

    fn open_launch(&self, launch_id: &str, sealed_b64: &str) -> Result<(LaunchKey, Value), Error> {
        let key = self.launch_key(launch_id)?.ok_or_else(|| Error::Protocol("no key for this launch".into()))?;
        let seed: [u8; 32] = unb64(&key.seed)?.try_into().map_err(|_| Error::Protocol("launch key".into()))?;
        let pt = open_with_launch(&seed, launch_id, &unb64(sealed_b64)?)?;
        let v = serde_json::from_slice(&pt).map_err(|_| Error::Protocol("the answer is not JSON".into()))?;
        Ok((key, v))
    }

    /// The bots' answers to this device's launches (answerWebAppQuery),
    /// opened. Each comes once; the app sends it with
    /// [`Session::webapp_send_result`] and closes the mini app.
    pub fn webapp_answers(&mut self) -> Result<Vec<WebAppAnswer>, Error> {
        let v = self.api.bots(&self.creds, Method::GET, "/v1/webapp/answers", None)?;
        let mut out = Vec::new();
        for a in v["answers"].as_array().into_iter().flatten() {
            let q = a["query_id"].as_str().unwrap_or("");
            if let Ok((key, result)) = self.open_launch(q, a["sealed"].as_str().unwrap_or("")) {
                if key.bot == a["bot"].as_str().unwrap_or("") {
                    out.push(WebAppAnswer { query_id: q.to_string(), bot: key.bot, group: key.group.and_then(|g| hex::decode(g).ok()), result });
                }
            }
        }
        Ok(out)
    }

    /// Sends a bot's InlineQueryResult as this person's message, "via @bot".
    pub fn webapp_send_result(&mut self, gid: &[u8], bot_account: &str, result: &Value) -> Result<String, Error> {
        let text = result_text(result).ok_or_else(|| Error::Usage("the result has no message to send".into()))?;
        let via = self.cached_bot(bot_account)?.map(|b| b.username).unwrap_or_else(|| bot_account.to_string());
        let id = crate::messages::new_id();
        let me = self.member_id();
        let p = Payload::WebApp(WebAppMsg::ViaText { id: id.clone(), text: text.clone(), via: via.clone() });
        let data = Some(serde_json::to_vec(&json!({ "via": via })).expect("JSON"));
        self.queue_payload(gid, &p, Some(&id), |s| s.store(gid, &id, &me, "text", Some(text.clone()), data, None).map(|_| ()))?;
        Ok(id)
    }

    /// The bot a message was sent "via" (answerWebAppQuery, shareMessage).
    pub fn message_via(&self, gid: &[u8], id: &str) -> Result<Option<String>, Error> {
        Ok(self.client.message(gid, id)?.and_then(|m| m.data).and_then(|d| serde_json::from_slice::<Value>(&d).ok()).and_then(|v| v["via"].as_str().map(str::to_string)))
    }

    /// The 1:1 chat with bot `account` this device is in, if any.
    pub fn bot_chat(&mut self, account: &str) -> Result<Option<Vec<u8>>, Error> {
        for g in self.group_ids()? {
            if self.group(&g)?.members().len() != 2 {
                continue;
            }
            if self.members(&g)?.iter().any(|m| m.bot.as_deref() == Some(account)) {
                return Ok(Some(g));
            }
        }
        Ok(None)
    }

    /// The 1:1 chats this device has with bots: (bot account, group).
    pub fn bot_chats(&mut self) -> Result<Vec<(String, Vec<u8>)>, Error> {
        let mut out = Vec::new();
        for g in self.group_ids()? {
            if self.group(&g)?.members().len() != 2 || self.group_status(&g)? != crate::GroupStatus::Accepted {
                continue;
            }
            if let Some(b) = self.members(&g)?.into_iter().find_map(|m| m.bot) {
                out.push((b, g));
            }
        }
        Ok(out)
    }

    fn bot_direct(&mut self, gid: &[u8], bot: &str) -> Result<(), Error> {
        let ms = self.members(gid)?;
        if ms.len() != 2 || !ms.iter().any(|m| m.bot.as_deref() == Some(bot)) {
            return Err(Error::Usage("only in the 1:1 chat with the bot".into()));
        }
        Ok(())
    }

    /// `WebApp.sendData` (keyboard button mini apps only, 1:1 with the bot).
    pub fn webapp_send_data(&mut self, gid: &[u8], bot: &str, data: &str, button_text: &str) -> Result<(), Error> {
        if data.is_empty() || data.len() > SEND_DATA_MAX {
            return Err(Error::Usage("sendData: 1 to 4096 bytes".into()));
        }
        self.bot_direct(gid, bot)?;
        self.send_payload(gid, &Payload::WebApp(WebAppMsg::Data { data: data.into(), button_text: button_text.chars().take(64).collect() }))?;
        Ok(())
    }

    /// requestChat / request_users results to the bot (UsersShared, ChatShared).
    pub fn webapp_send_shared(&mut self, gid: &[u8], bot: &str, request_id: &str, users: Vec<Value>, chat: Option<Value>) -> Result<(), Error> {
        self.bot_direct(gid, bot)?;
        self.send_payload(gid, &Payload::WebApp(WebAppMsg::Shared { request_id: request_id.into(), users, chat }))?;
        Ok(())
    }

    /// A prepared inline message for `shareMessage(id)`: the result and
    /// where it may go (`allow_user_chats`, ...).
    pub fn webapp_prepared(&self, bot: &str, id: &str) -> Result<(Value, Value), Error> {
        let v = self.api.bots(&self.creds, Method::GET, &format!("/v1/webapp/prepared/{bot}/{id}"), None)?;
        let (_, result) = self.open_launch(v["launch_id"].as_str().unwrap_or(""), v["sealed"].as_str().unwrap_or(""))?;
        Ok((result, v["allow"].clone()))
    }

    /// A prepared keyboard button for `requestChat(id)`.
    pub fn webapp_button(&self, bot: &str, id: &str) -> Result<Value, Error> {
        Ok(self.api.bots(&self.creds, Method::GET, &format!("/v1/webapp/button/{bot}/{id}"), None)?["button"].clone())
    }

    /// What this person allowed the bot; `write`/`emoji` change it.
    pub fn webapp_access(&self, bot: &str, write: Option<bool>, emoji: Option<bool>) -> Result<(bool, bool), Error> {
        let mut body = json!({});
        if let Some(w) = write {
            body["write"] = json!(w);
        }
        if let Some(e) = emoji {
            body["emoji"] = json!(e);
            self.client.set_app_data(&format!("{EMOJI_ACCESS}{bot}"), e.then_some(&b"1"[..]))?;
        }
        let v = self.api.bots(&self.creds, Method::POST, &format!("/v1/webapp/access/{bot}"), Some(&body))?;
        Ok((v["write"].as_bool().unwrap_or(false), v["emoji"].as_bool().unwrap_or(false)))
    }

    /// Mini apps bots ask this person to open for a join request:
    /// `(query_id, bot, chat hex, url)`.
    pub fn webapp_join_requests(&self) -> Result<Vec<(String, String, String, String)>, Error> {
        let v = self.api.bots(&self.creds, Method::GET, "/v1/webapp/join_requests", None)?;
        let s = |q: &Value, k: &str| q[k].as_str().unwrap_or("").to_string();
        Ok(v["queries"].as_array().into_iter().flatten().map(|q| (s(q, "query_id"), s(q, "bot"), s(q, "chat"), s(q, "url"))).collect())
    }

    // ----- CloudStorage ------------------------------------------------------

    fn cloud_secret(&self) -> Result<Zeroizing<[u8; 32]>, Error> {
        if let Some(v) = self.client.app_data(CLOUD_KEY)? {
            if let Ok(k) = <[u8; 32]>::try_from(v.as_slice()) {
                return Ok(Zeroizing::new(k));
            }
        }
        let k = random::<32>();
        self.client.set_app_data(CLOUD_KEY, Some(&k))?;
        Ok(Zeroizing::new(k))
    }

    fn cloud_derive(&self, label: &[u8], bot: &str, key: &str) -> Result<[u8; 32], Error> {
        let s = self.cloud_secret()?;
        let mut m = <Hmac<Sha256> as Mac>::new_from_slice(&s[..]).expect("HMAC takes any key");
        m.update(label);
        m.update(&(bot.len() as u32).to_be_bytes());
        m.update(bot.as_bytes());
        m.update(key.as_bytes());
        Ok(m.finalize().into_bytes().into())
    }

    fn cloud_id(&self, bot: &str, key: &str) -> Result<String, Error> {
        Ok(b64(&self.cloud_derive(b"tree/webapp/cloud/id/v1", bot, key)?))
    }

    fn cloud_seal(&self, bot: &str, id: &str, key: &str, value: &str) -> Result<String, Error> {
        use aes_gcm::aead::{Aead, KeyInit, Payload as AeadPayload};
        let k = Zeroizing::new(self.cloud_derive(b"tree/webapp/cloud/aead/v1", bot, "")?);
        let c = aes_gcm::Aes256Gcm::new_from_slice(&k[..]).expect("32-byte key");
        let nonce = random::<12>();
        let pt = serde_json::to_vec(&json!([key, value])).expect("JSON");
        let ct = c.encrypt(aes_gcm::Nonce::from_slice(&nonce), AeadPayload { msg: &pt, aad: id.as_bytes() }).map_err(|_| Error::Protocol("seal".into()))?;
        let mut out = nonce.to_vec();
        out.extend_from_slice(&ct);
        Ok(b64(&out))
    }

    fn cloud_open(&self, bot: &str, id: &str, sealed: &str) -> Result<(String, String), Error> {
        use aes_gcm::aead::{Aead, KeyInit, Payload as AeadPayload};
        let b = unb64(sealed)?;
        if b.len() < 12 {
            return Err(Error::Protocol("sealed value".into()));
        }
        let k = Zeroizing::new(self.cloud_derive(b"tree/webapp/cloud/aead/v1", bot, "")?);
        let c = aes_gcm::Aes256Gcm::new_from_slice(&k[..]).expect("32-byte key");
        let pt = c.decrypt(aes_gcm::Nonce::from_slice(&b[..12]), AeadPayload { msg: &b[12..], aad: id.as_bytes() }).map_err(|_| Error::Protocol("the stored value does not open".into()))?;
        let (k, v): (String, String) = serde_json::from_slice(&pt).map_err(|_| Error::Protocol("stored value".into()))?;
        Ok((k, v))
    }

    fn cloud_call(&self, bot: &str, body: Value) -> Result<Value, Error> {
        self.api.bots(&self.creds, Method::POST, &format!("/v1/webapp/storage/{bot}"), Some(&body))
    }

    /// CloudStorage.setItem.
    pub fn webapp_cloud_set(&self, bot: &str, key: &str, value: &str) -> Result<(), Error> {
        if !cloud_key_ok(key) {
            return Err(Error::Usage("KEY_INVALID".into()));
        }
        if value.chars().count() > CLOUD_VALUE_MAX {
            return Err(Error::Usage("VALUE_INVALID".into()));
        }
        let id = self.cloud_id(bot, key)?;
        let v = self.cloud_seal(bot, &id, key, value)?;
        self.cloud_call(bot, json!({ "op": "set", "items": [{ "k": id, "v": v }] }))?;
        Ok(())
    }

    /// CloudStorage.getItems: values in the order asked ("" when absent,
    /// as the reference script gives).
    pub fn webapp_cloud_get(&self, bot: &str, keys: &[String]) -> Result<Vec<String>, Error> {
        if keys.iter().any(|k| !cloud_key_ok(k)) {
            return Err(Error::Usage("KEY_INVALID".into()));
        }
        let ids: Vec<String> = keys.iter().map(|k| self.cloud_id(bot, k)).collect::<Result<_, _>>()?;
        let v = self.cloud_call(bot, json!({ "op": "get", "items": ids.iter().map(|k| json!({ "k": k })).collect::<Vec<_>>() }))?;
        let mut out = Vec::new();
        for (i, item) in v["items"].as_array().into_iter().flatten().enumerate() {
            let value = match item["v"].as_str() {
                Some(s) => self.cloud_open(bot, &ids[i], s).map(|(_, v)| v).unwrap_or_default(),
                None => String::new(),
            };
            out.push(value);
        }
        Ok(out)
    }

    /// CloudStorage.removeItems.
    pub fn webapp_cloud_remove(&self, bot: &str, keys: &[String]) -> Result<(), Error> {
        if keys.iter().any(|k| !cloud_key_ok(k)) {
            return Err(Error::Usage("KEY_INVALID".into()));
        }
        let ids: Vec<Value> = keys.iter().map(|k| self.cloud_id(bot, k).map(|i| json!({ "k": i }))).collect::<Result<_, _>>()?;
        self.cloud_call(bot, json!({ "op": "delete", "items": ids }))?;
        Ok(())
    }

    /// CloudStorage.getKeys (sorted).
    pub fn webapp_cloud_keys(&self, bot: &str) -> Result<Vec<String>, Error> {
        let v = self.cloud_call(bot, json!({ "op": "list" }))?;
        let mut keys: Vec<String> =
            v["items"].as_array().into_iter().flatten().filter_map(|i| self.cloud_open(bot, i["k"].as_str()?, i["v"].as_str()?).ok().map(|(k, _)| k)).collect();
        keys.sort();
        Ok(keys)
    }

    // ----- DeviceStorage / SecureStorage --------------------------------------

    fn local_map(&self, prefix: &str, bot: &str) -> Result<std::collections::BTreeMap<String, String>, Error> {
        Ok(self.app_get(&format!("{prefix}{bot}"))?.unwrap_or_default())
    }

    /// DeviceStorage / SecureStorage setItem (`value` none: remove). Errors
    /// as the reference: `QUOTA_EXCEEDED` (`BotStorage.java:270`, `:283`).
    pub fn webapp_local_set(&self, secure: bool, bot: &str, key: &str, value: Option<&str>) -> Result<(), Error> {
        let prefix = if secure { SECURE } else { DEVICE };
        if key.len() + value.map_or(0, str::len) > DEVICE_STORAGE_MAX {
            return Err(Error::Usage("QUOTA_EXCEEDED".into()));
        }
        let mut m = self.local_map(prefix, bot)?;
        match value {
            Some(v) => m.insert(key.to_string(), v.to_string()),
            None => m.remove(key),
        };
        if secure && m.len() > SECURE_STORAGE_MAX_KEYS {
            return Err(Error::Usage("QUOTA_EXCEEDED".into()));
        }
        if serde_json::to_vec(&m).expect("JSON").len() > DEVICE_STORAGE_MAX {
            return Err(Error::Usage("QUOTA_EXCEEDED".into()));
        }
        self.app_put(&format!("{prefix}{bot}"), Some(&m))
    }

    pub fn webapp_local_get(&self, secure: bool, bot: &str, key: &str) -> Result<Option<String>, Error> {
        Ok(self.local_map(if secure { SECURE } else { DEVICE }, bot)?.remove(key))
    }

    pub fn webapp_local_clear(&self, secure: bool, bot: &str) -> Result<(), Error> {
        self.app_put::<Value>(&format!("{}{bot}", if secure { SECURE } else { DEVICE }), None)
    }

    // ----- Receiving ---------------------------------------------------------

    pub(crate) fn on_webapp(&mut self, gid: &[u8], from: tree_core::MemberId, m: WebAppMsg, events: &mut Vec<Event>) -> Result<(), Error> {
        let sender_bot = self.bot_member(gid, &from)?;
        match m {
            WebAppMsg::ViaText { id, text, via } => {
                // An ordinary text of the sender, then marked "via".
                let p = Payload::Text { id: id.clone(), text, fmt: false, mentions: vec![], all: false, preview: None, silent: false, fwd: false, topic: None, re: None, kb: vec![], q: None, xr: None, ents: vec![] };
                self.on_message(gid, from, p, None, events)?;
                if let Some(msg) = self.client.message(gid, &id)? {
                    let mut d: Value = msg.data.as_deref().and_then(|d| serde_json::from_slice(d).ok()).unwrap_or_else(|| json!({}));
                    d["via"] = json!(via.chars().take(64).collect::<String>());
                    self.client.set_message_data(gid, &id, Some(&serde_json::to_vec(&d).expect("JSON")))?;
                }
            }
            WebAppMsg::EmojiStatus { emoji, until } => {
                // Only from a bot this person allowed, in the 1:1 with it.
                let Some(bot) = sender_bot else { return Ok(()) };
                if self.client.app_data(&format!("{EMOJI_ACCESS}{bot}"))?.is_some() && self.group(gid)?.members().len() == 2 {
                    events.push(Event::WebApp { group: gid.to_vec(), from, msg: WebAppMsg::EmojiStatus { emoji, until } });
                }
            }
            // Person to bot: only a bot's device acts on these.
            other @ (WebAppMsg::Data { .. } | WebAppMsg::Shared { .. } | WebAppMsg::WriteAllowed { .. }) => {
                if self.bot_self()?.is_some() && sender_bot.is_none() {
                    events.push(Event::WebApp { group: gid.to_vec(), from, msg: other });
                }
            }
        }
        Ok(())
    }

    // ----- The bot's gateway device -----------------------------------------

    /// answerWebAppQuery: seals the result to the launch and hands it to the
    /// server for the launching device.
    pub fn gateway_answer_web_app_query(&self, query_id: &str, result: &Value) -> Result<(), Error> {
        let q = self.api.bots(&self.creds, Method::POST, "/v1/bots/gateway/webapp/query", Some(&json!({ "query_id": query_id })))?;
        let key = unb64(q["answer_key"].as_str().unwrap_or(""))?;
        let sealed = seal_to_launch(&key, query_id, &serde_json::to_vec(result).expect("JSON"))?;
        self.api.bots(&self.creds, Method::POST, "/v1/bots/gateway/webapp/answer", Some(&json!({ "query_id": query_id, "sealed": b64(&sealed) })))?;
        Ok(())
    }

    /// savePreparedInlineMessage: sealed to the person's latest launch.
    pub fn gateway_save_prepared(&self, user: &str, result: &Value, allow: &Value) -> Result<Value, Error> {
        let k = self.api.bots(&self.creds, Method::POST, "/v1/bots/gateway/webapp/prepared_key", Some(&json!({ "user_id": user })))?;
        let launch = k["launch_id"].as_str().unwrap_or("").to_string();
        let sealed = seal_to_launch(&unb64(k["answer_key"].as_str().unwrap_or(""))?, &launch, &serde_json::to_vec(result).expect("JSON"))?;
        self.api.bots(&self.creds, Method::POST, "/v1/bots/gateway/webapp/prepared", Some(&json!({ "user_id": user, "launch_id": launch, "sealed": b64(&sealed), "allow": allow })))
    }

    /// savePreparedKeyboardButton.
    pub fn gateway_save_button(&self, user: &str, button: &Value) -> Result<Value, Error> {
        self.api.bots(&self.creds, Method::POST, "/v1/bots/gateway/webapp/button", Some(&json!({ "user_id": user, "button": button })))
    }

    /// setUserEmojiStatus: only for a person who allowed it (server), in the
    /// 1:1 chat with them; their devices apply it.
    pub fn gateway_set_emoji_status(&mut self, user: &str, emoji: Option<&str>, until: i64) -> Result<(), Error> {
        let ok = self.api.bots(&self.creds, Method::POST, "/v1/bots/gateway/webapp/emoji_access", Some(&json!({ "user_id": user })))?;
        if !ok["allowed"].as_bool().unwrap_or(false) {
            return Err(Error::Usage("USER_EMOJI_STATUS_ACCESS_DENIED: the user did not allow this bot to set their emoji status".into()));
        }
        let gid = self.chat_with_account(user)?.ok_or_else(|| Error::Usage("there is no chat with this user".into()))?;
        self.send_payload(&gid, &Payload::WebApp(WebAppMsg::EmojiStatus { emoji: emoji.filter(|e| !e.is_empty()).map(str::to_string), until }))?;
        Ok(())
    }

    /// The 1:1 chat this device has with account `account`.
    pub fn chat_with_account(&mut self, account: &str) -> Result<Option<Vec<u8>>, Error> {
        for g in self.group_ids()? {
            if self.group(&g)?.members().len() != 2 {
                continue;
            }
            if self.members(&g)?.iter().any(|m| m.account.as_deref() == Some(account)) {
                return Ok(Some(g));
            }
        }
        Ok(None)
    }

    /// A join request reached this bot: its query id (ChatJoinRequest.query_id).
    pub fn gateway_join_query(&self, gid: &[u8], user: &str) -> Result<String, Error> {
        let v = self.api.bots(&self.creds, Method::POST, "/v1/bots/gateway/webapp/join_query", Some(&json!({ "chat": hex::encode(gid), "user_id": user })))?;
        Ok(v["query_id"].as_str().unwrap_or("").to_string())
    }

    /// sendChatJoinRequestWebApp.
    pub fn gateway_join_webapp(&self, query_id: &str, url: &str) -> Result<(), Error> {
        self.api.bots(&self.creds, Method::POST, "/v1/bots/gateway/webapp/join_webapp", Some(&json!({ "query_id": query_id, "url": url })))?;
        Ok(())
    }

    /// answerChatJoinRequestQuery: approves or declines in the group (this
    /// bot's device must be an admin there); `queue` leaves it to the admins.
    pub fn gateway_join_answer(&mut self, query_id: &str, result: &str) -> Result<(), Error> {
        let v = self.api.bots(&self.creds, Method::POST, "/v1/bots/gateway/webapp/join_answer", Some(&json!({ "query_id": query_id, "result": result })))?;
        let gid = hex::decode(v["chat"].as_str().unwrap_or("")).map_err(|_| Error::Protocol("chat".into()))?;
        let user = v["user_id"].as_str().unwrap_or("").to_string();
        match result {
            "approve" => {
                self.approve_join(&gid, &user)?;
            }
            "decline" => self.decline_join(&gid, &user)?,
            _ => {}
        }
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn sealed_answers_open_only_with_their_launch() {
        let seed = random::<32>();
        let pk = launch_public(&seed);
        let s = seal_to_launch(&pk, "q1", b"{\"type\":\"article\"}").unwrap();
        assert_eq!(open_with_launch(&seed, "q1", &s).unwrap(), b"{\"type\":\"article\"}");
        assert!(open_with_launch(&seed, "q2", &s).is_err(), "bound to the launch id");
        assert!(open_with_launch(&random::<32>(), "q1", &s).is_err(), "another device's key");
        let mut bad = s.clone();
        *bad.last_mut().unwrap() ^= 1;
        assert!(open_with_launch(&seed, "q1", &bad).is_err());
    }

    #[test]
    fn webapp_messages_round_trip() {
        for m in [
            WebAppMsg::Data { data: "x".into(), button_text: "Order".into() },
            WebAppMsg::ViaText { id: "01".into(), text: "hi".into(), via: "shop_bot".into() },
            WebAppMsg::EmojiStatus { emoji: Some("5368324170671202286".into()), until: 0 },
            WebAppMsg::Shared { request_id: "1".into(), users: vec![json!({ "user_id": "a" })], chat: None },
            WebAppMsg::WriteAllowed { from_request: true, web_app_name: None },
        ] {
            let p = Payload::WebApp(m.clone());
            assert_eq!(Payload::decode(&p.encode()), Some(p));
        }
    }

    #[test]
    fn results_become_text_and_keys_are_checked() {
        assert_eq!(result_text(&json!({ "type": "article", "title": "T", "input_message_content": { "message_text": "Bought!" } })).as_deref(), Some("Bought!"));
        assert_eq!(result_text(&json!({ "type": "photo", "photo_url": "https://x/p.jpg", "caption": "Cat" })).as_deref(), Some("Cat\nhttps://x/p.jpg"));
        assert_eq!(result_text(&json!({ "type": "article" })), None);
        assert!(cloud_key_ok("a_B-9") && !cloud_key_ok("") && !cloud_key_ok("a b") && !cloud_key_ok(&"k".repeat(129)));
        assert_eq!(chat_instance(b"g", "bot1"), chat_instance(b"g", "bot1"));
        assert_ne!(chat_instance(b"g", "bot1"), chat_instance(b"g", "bot2"));
    }
}
