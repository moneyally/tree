//! Secretgram Premium (docs/PARITY.md 14).
//!
//! A person subscribes to the service; nothing moves between people (rule 5).
//! The server keeps `premium(account, until)` and signs it with its premium
//! key (Ed25519, a random seed kept in `server_secrets` as `premium`):
//!
//! `sig = Ed25519(premium key, "tree/premium/v1" || len(account) u32 || account || until i64)`, all big-endian.
//!
//! The member's app sends `(until, sig)` with its premium look inside MLS;
//! every receiving device checks it against the server's premium public key
//! (`GET /v1/premium/key`), so the server never sees the look and nobody can
//! fake it.
//!
//! * `GET /v1/premium/key` — the public key (no sign-in).
//! * `GET /v1/premium` — the caller's `until` (0: none) and, while premium, the signature.
//! * `POST /v1/premium/purchase` — a store receipt. No store is wired to this
//!   server yet: answers `501 PAYMENTS_NOT_CONFIGURED` (store billing and
//!   refunds: 변호사 확인 필요).
//! * `POST /v1/accounts/{id}/premium` (operator, `X-Tree-Admin`) — grant or
//!   end by hand: `{"until": <unix seconds>}` (0 ends it).
//! * `server.premium` released: every endpoint but the key answers `LOCKED_BY_SERVER`.

use axum::extract::{Path, State};
use axum::http::{HeaderMap, StatusCode};
use axum::Json;
use ed25519_dalek::{Signer, SigningKey};
use serde::Deserialize;
use serde_json::{json, Value};
use sqlx::{Row, SqlitePool};

use crate::auth::{check_admin, NoBody, Signed};
use crate::error::{ApiError, ApiResult};
use crate::features::{is_applied, PREMIUM};
use crate::util::{b64, check_id, now_secs, random_bytes};
use crate::{json_body, AppState};

const LABEL: &[u8] = b"tree/premium/v1";

/// What the premium key signs.
pub fn signed_bytes(account: &str, until: i64) -> Vec<u8> {
    let mut m = Vec::with_capacity(LABEL.len() + 4 + account.len() + 8);
    m.extend_from_slice(LABEL);
    m.extend_from_slice(&(account.len() as u32).to_be_bytes());
    m.extend_from_slice(account.as_bytes());
    m.extend_from_slice(&until.to_be_bytes());
    m
}

/// The premium signing key, made once and kept in the database.
pub async fn signing_key(db: &SqlitePool) -> Result<SigningKey, sqlx::Error> {
    let read = |v: Vec<u8>| -> Result<SigningKey, sqlx::Error> {
        let seed: [u8; 32] = v.as_slice().try_into().map_err(|_| sqlx::Error::Protocol("the stored premium key is damaged".into()))?;
        Ok(SigningKey::from_bytes(&seed))
    };
    if let Some(r) = sqlx::query("SELECT value FROM server_secrets WHERE name = 'premium'").fetch_optional(db).await? {
        return read(r.try_get("value")?);
    }
    let seed: [u8; 32] = random_bytes();
    sqlx::query("INSERT OR IGNORE INTO server_secrets (name, value) VALUES ('premium', ?)").bind(seed.as_slice()).execute(db).await?;
    // Another process may have won the insert: use what is stored.
    let r = sqlx::query("SELECT value FROM server_secrets WHERE name = 'premium'").fetch_one(db).await?;
    read(r.try_get("value")?)
}

async fn on(state: &AppState) -> ApiResult<()> {
    if is_applied(&state.db, PREMIUM).await? {
        Ok(())
    } else {
        Err(ApiError::forbidden("LOCKED_BY_SERVER", "premium is released by the operator"))
    }
}

async fn until_of(db: &SqlitePool, account: &str) -> ApiResult<i64> {
    Ok(sqlx::query("SELECT until FROM premium WHERE account_id = ?").bind(account).fetch_optional(db).await?
        .map(|r| r.try_get::<i64, _>("until")).transpose()?.unwrap_or(0))
}

/// `GET /v1/premium/key`
pub async fn key(State(state): State<AppState>) -> ApiResult<Json<Value>> {
    let k = signing_key(&state.db).await?;
    Ok(Json(json!({ "key": b64(k.verifying_key().as_bytes()) })))
}

/// `GET /v1/premium`
pub async fn status(State(state): State<AppState>, req: Signed<NoBody>) -> ApiResult<Json<Value>> {
    on(&state).await?;
    let account = &req.device.account_id;
    let until = until_of(&state.db, account).await?;
    if until <= now_secs() {
        return Ok(Json(json!({ "until": 0 })));
    }
    let sig = signing_key(&state.db).await?.sign(&signed_bytes(account, until));
    Ok(Json(json!({ "until": until, "sig": b64(&sig.to_bytes()) })))
}

#[derive(Deserialize)]
pub struct Purchase {
    pub store: String,
    pub receipt: String,
}
json_body!(Purchase, |_c| 16 * 1024);

/// `POST /v1/premium/purchase`
pub async fn purchase(State(state): State<AppState>, req: Signed<Purchase>) -> ApiResult<Json<Value>> {
    on(&state).await?;
    req.device.refuse_bot()?;
    let _ = (&req.body.store, &req.body.receipt);
    Err(ApiError::new(StatusCode::NOT_IMPLEMENTED, "PAYMENTS_NOT_CONFIGURED", "no store is connected to this server yet"))
}

#[derive(Deserialize)]
pub struct Grant {
    pub until: i64,
}

/// `POST /v1/accounts/{id}/premium` (operator)
pub async fn grant(State(state): State<AppState>, Path(id): Path<String>, headers: HeaderMap, Json(g): Json<Grant>) -> ApiResult<Json<Value>> {
    check_admin(&state.cfg, &headers)?;
    check_id(&id, "account id")?;
    let exists = sqlx::query("SELECT 1 FROM accounts WHERE id = ?").bind(&id).fetch_optional(&state.db).await?.is_some();
    if !exists {
        return Err(ApiError::not_found("no such account"));
    }
    if g.until <= 0 {
        sqlx::query("DELETE FROM premium WHERE account_id = ?").bind(&id).execute(&state.db).await?;
    } else {
        sqlx::query("INSERT INTO premium (account_id, until, source, updated_at) VALUES (?, ?, 'operator', ?)
                     ON CONFLICT(account_id) DO UPDATE SET until = excluded.until, source = excluded.source, updated_at = excluded.updated_at")
            .bind(&id).bind(g.until).bind(now_secs()).execute(&state.db).await?;
    }
    Ok(Json(json!({ "until": g.until.max(0) })))
}
