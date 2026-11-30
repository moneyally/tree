//! Dice (`sendDice`, the reference's dice emoji), docs/BOT_GATEWAY.md.
//!
//! A die message is end-to-end encrypted like any other, so the server
//! cannot throw it the way the reference's server does. Instead it draws
//! the face for a message id the sender names and signs it with its dice
//! key (Ed25519, a random seed in `server_secrets` as `dice`):
//!
//! `sig = Ed25519(dice key, "tree/dice/v1" || len(id) u32 || id || len(emoji) u32 || emoji || value u32)`, big-endian.
//!
//! Every receiving device checks the signature, so the sender cannot pick
//! the face. The same id always gets the same face. A sender can still
//! throw several ids and send only one it likes; at most [`PER_MINUTE`]
//! throws an account a minute keep that small.
//!
//! * `GET /v1/dice/key` — the public key.
//! * `POST /v1/dice` `{id, emoji}` — `{value, sig}`.

use axum::extract::State;
use axum::Json;
use ed25519_dalek::{Signer, SigningKey};
use serde::Deserialize;
use serde_json::{json, Value};
use sqlx::{Row, SqlitePool};

use crate::auth::{NoBody, Signed};
use crate::error::{ApiError, ApiResult};
use crate::util::{b64, now_secs, random_bytes};
use crate::{json_body, AppState};

/// Throws per account per minute.
pub const PER_MINUTE: i64 = 30;

/// The emoji and their faces (api.html sendDice).
const DICE: [(&str, u32); 6] = [("🎲", 6), ("🎯", 6), ("🏀", 5), ("⚽", 5), ("🎳", 6), ("🎰", 64)];

pub fn signed_bytes(id: &str, emoji: &str, value: u32) -> Vec<u8> {
    let mut m = b"tree/dice/v1".to_vec();
    for part in [id.as_bytes(), emoji.as_bytes()] {
        m.extend_from_slice(&(part.len() as u32).to_be_bytes());
        m.extend_from_slice(part);
    }
    m.extend_from_slice(&value.to_be_bytes());
    m
}

async fn signing_key(db: &SqlitePool) -> Result<SigningKey, sqlx::Error> {
    let read = |v: Vec<u8>| -> Result<SigningKey, sqlx::Error> {
        let seed: [u8; 32] = v.as_slice().try_into().map_err(|_| sqlx::Error::Protocol("the stored dice key is damaged".into()))?;
        Ok(SigningKey::from_bytes(&seed))
    };
    if let Some(r) = sqlx::query("SELECT value FROM server_secrets WHERE name = 'dice'").fetch_optional(db).await? {
        return read(r.try_get("value")?);
    }
    let seed: [u8; 32] = random_bytes();
    sqlx::query("INSERT OR IGNORE INTO server_secrets (name, value) VALUES ('dice', ?)").bind(seed.as_slice()).execute(db).await?;
    let r = sqlx::query("SELECT value FROM server_secrets WHERE name = 'dice'").fetch_one(db).await?;
    read(r.try_get("value")?)
}

/// `GET /v1/dice/key`
pub async fn key(State(state): State<AppState>, _req: Signed<NoBody>) -> ApiResult<Json<Value>> {
    let k = signing_key(&state.db).await?;
    Ok(Json(json!({ "key": b64(k.verifying_key().as_bytes()) })))
}

#[derive(Deserialize)]
pub struct Throw {
    pub id: String,
    pub emoji: String,
}
json_body!(Throw, |_c| 1024);

/// A uniform face in 1..=n (rejection sampling).
fn draw(n: u32) -> u32 {
    let limit = u32::MAX - u32::MAX % n;
    loop {
        let x = u32::from_le_bytes(random_bytes());
        if x < limit {
            return x % n + 1;
        }
    }
}

/// `POST /v1/dice`
pub async fn throw(State(state): State<AppState>, req: Signed<Throw>) -> ApiResult<Json<Value>> {
    let t = &req.body;
    let faces = DICE.iter().find(|(e, _)| *e == t.emoji).map(|(_, n)| *n).ok_or_else(|| ApiError::bad_request("emoji is one of 🎲 🎯 🏀 ⚽ 🎳 🎰"))?;
    if t.id.is_empty() || t.id.len() > 64 || !t.id.bytes().all(|b| b.is_ascii_hexdigit()) {
        return Err(ApiError::bad_request("id is a message id (hex)"));
    }
    let account = &req.device.account_id;
    let now = now_secs();
    sqlx::query("DELETE FROM dice_throws WHERE at < ?").bind(now - 86_400).execute(&state.db).await?;
    let existing = sqlx::query("SELECT account_id, emoji, value FROM dice_throws WHERE id = ?").bind(&t.id).fetch_optional(&state.db).await?;
    let value = match existing {
        Some(r) => {
            let (a, e, v): (String, String, i64) = (r.try_get("account_id")?, r.try_get("emoji")?, r.try_get("value")?);
            if a != *account || e != t.emoji {
                return Err(ApiError::bad_request("that id was thrown already"));
            }
            v as u32
        }
        None => {
            let recent: i64 = sqlx::query("SELECT COUNT(*) AS n FROM dice_throws WHERE account_id = ? AND at > ?").bind(account).bind(now - 60).fetch_one(&state.db).await?.try_get("n")?;
            if recent >= PER_MINUTE {
                return Err(ApiError::rate_limited(60));
            }
            let v = draw(faces);
            sqlx::query("INSERT INTO dice_throws (id, account_id, emoji, value, at) VALUES (?, ?, ?, ?, ?)").bind(&t.id).bind(account).bind(&t.emoji).bind(v as i64).bind(now).execute(&state.db).await?;
            v
        }
    };
    let sig = signing_key(&state.db).await?.sign(&signed_bytes(&t.id, &t.emoji, value));
    Ok(Json(json!({ "value": value, "sig": b64(&sig.to_bytes()) })))
}

#[cfg(test)]
mod tests {
    #[test]
    fn faces_are_in_range_and_bytes_match_the_client() {
        for n in [5, 6, 64] {
            for _ in 0..500 {
                let v = super::draw(n);
                assert!((1..=n).contains(&v));
            }
        }
        assert_eq!(super::signed_bytes("ab", "🎲", 3), tree_client_bytes("ab", "🎲", 3));
    }

    // The same layout as tree_client::bot_kit::dice_signed_bytes (kept in step by hand).
    fn tree_client_bytes(id: &str, emoji: &str, value: u32) -> Vec<u8> {
        let mut m = b"tree/dice/v1".to_vec();
        m.extend_from_slice(&(id.len() as u32).to_be_bytes());
        m.extend_from_slice(id.as_bytes());
        m.extend_from_slice(&(emoji.len() as u32).to_be_bytes());
        m.extend_from_slice(emoji.as_bytes());
        m.extend_from_slice(&value.to_be_bytes());
        m
    }
}
