//! Two-step verification: the encrypted hint of a recovery password
//! (wave A3, tree-core `recovery.rs`).
//!
//! With a recovery password the account's recovery key comes from the phrase
//! **and** the password (the device registers it with `/v1/recovery/apply`
//! as before). So that a new device knows a password is needed and can show
//! its hint, the account's device stores here a lookup id and the hint, both
//! derived from / encrypted under the phrase. Anyone may ask by lookup id
//! (a new device has no credentials yet); the id is 256 bits derived from
//! the phrase, so only someone with the phrase can name it. The server
//! cannot read the hint and never sees the password.

use std::net::SocketAddr;

use axum::extract::{ConnectInfo, Path, State};
use axum::http::HeaderMap;
use axum::Json;
use serde::Deserialize;
use serde_json::{json, Value};
use sqlx::Row as _;

use crate::auth::{NoBody, Signed};
use crate::error::{ApiError, ApiResult};
use crate::util::{b64, today, unb64};
use crate::{json_body, AppState};

/// Largest sealed hint (nonce, 64 characters of UTF-8, tag).
pub const MAX_SEALED_HINT: usize = 12 + 64 * 4 + 16;

#[derive(Deserialize)]
pub struct SetReq {
    /// The phrase's lookup id (hex, 32 bytes).
    pub lookup: String,
    /// The sealed hint (base64).
    pub hint: String,
}
json_body!(SetReq, |_cfg| 1024);

fn lookup(hex_id: &str) -> ApiResult<Vec<u8>> {
    let v = hex::decode(hex_id).map_err(|_| ApiError::bad_request("lookup must be hex"))?;
    if v.len() != 32 {
        return Err(ApiError::bad_request("lookup must be 32 bytes"));
    }
    Ok(v)
}

/// `PUT /v1/recovery/password` — my account has a recovery password now:
/// its lookup id and sealed hint (replaces the previous ones).
pub async fn set(State(state): State<AppState>, req: Signed<SetReq>) -> ApiResult<Json<Value>> {
    req.device.refuse_bot()?;
    let id = lookup(&req.body.lookup)?;
    let hint = unb64(&req.body.hint, "hint")?;
    if hint.len() < 28 || hint.len() > MAX_SEALED_HINT {
        return Err(ApiError::bad_request("hint size"));
    }
    let r = sqlx::query(
        "INSERT INTO recovery_password (account_id, lookup, hint, set_day) VALUES (?1, ?2, ?3, ?4) \
         ON CONFLICT (account_id) DO UPDATE SET lookup = ?2, hint = ?3, set_day = ?4",
    )
    .bind(&req.device.account_id)
    .bind(&id)
    .bind(&hint)
    .bind(today())
    .execute(&state.db)
    .await;
    match r {
        Err(e) if e.as_database_error().is_some_and(|d| d.is_unique_violation()) => {
            Err(ApiError::new(axum::http::StatusCode::CONFLICT, "ALREADY_EXISTS", "this lookup id is registered elsewhere"))
        }
        r => {
            r?;
            Ok(Json(json!({ "password": true })))
        }
    }
}

/// `DELETE /v1/recovery/password` — the password was turned off.
pub async fn clear(State(state): State<AppState>, req: Signed<NoBody>) -> ApiResult<Json<Value>> {
    req.device.refuse_bot()?;
    sqlx::query("DELETE FROM recovery_password WHERE account_id = ?").bind(&req.device.account_id).execute(&state.db).await?;
    Ok(Json(json!({ "password": false })))
}

/// `GET /v1/recovery/password/{lookup}` — public, per-IP limited like
/// recovery itself: the sealed hint, or 404 (no password for this phrase).
pub async fn hint(
    State(state): State<AppState>,
    ConnectInfo(peer): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    Path(id): Path<String>,
) -> ApiResult<Json<Value>> {
    state.rate_signup(state.client_ip(&headers, peer))?;
    let id = lookup(&id)?;
    let row = sqlx::query("SELECT hint FROM recovery_password WHERE lookup = ?").bind(&id).fetch_optional(&state.db).await?;
    let Some(row) = row else { return Err(ApiError::not_found("no recovery password")) };
    let h: Vec<u8> = row.try_get("hint")?;
    Ok(Json(json!({ "hint": b64(&h) })))
}
