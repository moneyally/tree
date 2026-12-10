//! Call relay credentials (docs/PROTOCOL.md 8.18).
//!
//! Call media never passes through this server: it goes peer to peer or
//! through a TURN relay (coturn, `deploy/coturn/`). This endpoint only hands
//! a signed-in device short-lived relay credentials in the TURN REST API
//! form coturn checks with `use-auth-secret` / `static-auth-secret`
//! (draft-uberti-behave-turn-rest-00 §2.2):
//!
//! ```text
//! username   = "<expiry unix seconds>:<random id>"
//! credential = base64(HMAC-SHA1(TURN_SECRET, username))
//! ```
//!
//! The relay learns neither the account nor the device (the id is random
//! per request); it sees only the encrypted media (DTLS-SRTP around SFrame,
//! whose keys come from the chat's MLS group). The server learns that the
//! device asked for credentials, which it already knows from the
//! signalling messages it carries.

use axum::extract::State;
use axum::Json;
use base64::Engine;
use hmac::{Hmac, Mac};
use serde_json::{json, Value};

use crate::auth::{NoBody, Signed};
use crate::error::ApiResult;
use crate::util::now_secs;
use crate::{json_body, AppState};

type HmacSha1 = Hmac<sha1::Sha1>;

/// Credentials for `username` under `secret`, as coturn computes them.
pub fn turn_password(secret: &str, username: &str) -> String {
    let mut mac = HmacSha1::new_from_slice(secret.as_bytes()).expect("HMAC takes any key length");
    mac.update(username.as_bytes());
    base64::engine::general_purpose::STANDARD.encode(mac.finalize().into_bytes())
}

/// `GET /v1/calls/ice`: the STUN and TURN servers for a call, with relay
/// credentials valid for `TURN_TTL_SECS`.
pub async fn ice_servers(State(state): State<AppState>, _req: Signed<NoBody>) -> ApiResult<Json<Value>> {
    let cfg = &state.cfg;
    let mut servers = Vec::new();
    if !cfg.stun_urls.is_empty() {
        servers.push(json!({ "urls": cfg.stun_urls }));
    }
    let mut ttl = 0;
    if let (false, Some(secret)) = (cfg.turn_urls.is_empty(), cfg.turn_secret.as_ref()) {
        let mut id = [0u8; 12];
        getrandom::getrandom(&mut id).expect("operating system random number generator failed");
        ttl = cfg.turn_ttl_secs;
        let username = format!("{}:{}", now_secs() + ttl as i64, hex::encode(id));
        let credential = turn_password(&secret.0, &username);
        servers.push(json!({ "urls": cfg.turn_urls, "username": username, "credential": credential }));
    }
    Ok(Json(json!({ "servers": servers, "ttl": ttl, "sfu": cfg.sfu_url.is_some() && cfg.sfu_secret.is_some() })))
}

/// A join token for the group call relay, in `tree-sfu`'s format:
/// `<expiry>:<random>:<base64 HMAC-SHA256(secret, "tree-sfu-v1|" room "|"
/// expiry "|" random)>`.
pub fn sfu_token(secret: &str, room: &str, expiry: i64) -> String {
    let mut n = [0u8; 12];
    getrandom::getrandom(&mut n).expect("operating system random number generator failed");
    let nonce = hex::encode(n);
    let mut m = Hmac::<sha2::Sha256>::new_from_slice(secret.as_bytes()).expect("any key length");
    m.update(format!("tree-sfu-v1|{room}|{expiry}|{nonce}").as_bytes());
    format!("{expiry}:{nonce}:{}", base64::engine::general_purpose::STANDARD.encode(m.finalize().into_bytes()))
}

#[derive(serde::Deserialize)]
pub struct SfuReq {
    pub room: String,
}
json_body!(SfuReq, |_cfg| 256);

/// `POST /v1/calls/sfu` `{room}`: the relay's URL and a join token for the
/// room (valid 1 hour); `503 SFU_UNAVAILABLE` without a relay.
pub async fn sfu(State(state): State<AppState>, req: Signed<SfuReq>) -> ApiResult<Json<Value>> {
    let cfg = &state.cfg;
    let (Some(url), Some(secret)) = (cfg.sfu_url.as_ref(), cfg.sfu_secret.as_ref()) else {
        return Err(crate::error::ApiError::new(axum::http::StatusCode::SERVICE_UNAVAILABLE, "SFU_UNAVAILABLE", "no group call relay is configured"));
    };
    let room = &req.body.room;
    if room.is_empty() || room.len() > 64 || !room.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'-') {
        return Err(crate::error::ApiError::new(axum::http::StatusCode::BAD_REQUEST, "BAD_ROOM", "room id: 1-64 letters, digits or -"));
    }
    Ok(Json(json!({ "url": url, "token": sfu_token(&secret.0, room, now_secs() + 3600) })))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn password_matches_the_turn_rest_api() {
        // HMAC-SHA1("secret", "1700000000:abc"), base64 — computed with
        // `printf '1700000000:abc' | openssl dgst -sha1 -hmac secret -binary | base64`.
        assert_eq!(turn_password("secret", "1700000000:abc"), "JHgegmW+/B84iarkT5SFAOC1Iqw=");
    }
}
