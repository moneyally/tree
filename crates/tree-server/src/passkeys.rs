//! Passkeys (reference PasskeysActivity, TL account.getPasskeys / login with a
//! passkey): WebAuthn credentials that let a new device join its account,
//! like the recovery phrase does (PROTOCOL.md 8.6), without typing it.
//!
//! Standard WebAuthn Level 3 with "none" attestation: on registration the
//! device sends the credential's public key as SubjectPublicKeyInfo
//! (`getPublicKey()`; ES256 = -7 on P-256, or EdDSA = -8 on Ed25519) and the
//! client data it signed over our challenge. On login the authenticator signs
//! `authenticatorData || SHA-256(clientDataJSON)`; the server checks the
//! challenge it gave (one use, 5 minutes), the type, the RP id hash, the
//! user-presence flag, the signature with the stored key and that the
//! signature counter does not go back. Signature checks use the audited
//! RustCrypto `p256` / `ed25519-dalek` crates.
//!
//! Off unless the operator sets `PASSKEY_RP_ID` (the domain the apps are
//! associated with); otherwise every endpoint answers `503 PASSKEYS_UNAVAILABLE`.
//! What the server keeps: per account, the credential id, its public key, a
//! name the user chose (or the provider's), creation and last-use days.

use std::collections::HashMap;
use std::net::SocketAddr;
use std::sync::{Mutex, OnceLock};
use std::time::{Duration, Instant};

use axum::extract::{ConnectInfo, Path, Request, State};
use axum::http::{HeaderMap, StatusCode};
use axum::Json;
use base64::Engine;
use serde::Deserialize;
use serde_json::{json, Value};
use sha2::{Digest, Sha256};
use sqlx::Row as _;

use crate::accounts::pow_ok;
use crate::auth::{parse_json, parse_public_key, read_body, AuthHeaders, NoBody, Signed};
use crate::error::{ApiError, ApiResult};
use crate::util::{new_id, now_secs, today};
use crate::{json_body, AppState};

/// ES256 and EdDSA (COSE algorithm ids).
pub const ES256: i64 = -7;
pub const EDDSA: i64 = -8;
/// Passkeys per account (reference: no limit stated; ours keeps the list short).
pub const MAX_PER_ACCOUNT: i64 = 10;
const CHALLENGE_TTL: Duration = Duration::from_secs(300);

fn b64u(b: &[u8]) -> String {
    base64::engine::general_purpose::URL_SAFE_NO_PAD.encode(b)
}

fn unb64u(s: &str, what: &'static str) -> ApiResult<Vec<u8>> {
    base64::engine::general_purpose::URL_SAFE_NO_PAD
        .decode(s.trim_end_matches('='))
        .map_err(|_| ApiError::bad_request(format!("{what} must be base64url")))
}

/// Outstanding challenges: challenge -> (account for registration or None for login, expiry). Memory only.
fn challenges() -> &'static Mutex<HashMap<Vec<u8>, (Option<String>, Instant)>> {
    static C: OnceLock<Mutex<HashMap<Vec<u8>, (Option<String>, Instant)>>> = OnceLock::new();
    C.get_or_init(Default::default)
}

fn new_challenge(account: Option<String>) -> Vec<u8> {
    let mut c = vec![0u8; 32];
    getrandom::getrandom(&mut c).expect("random");
    let mut m = challenges().lock().unwrap_or_else(|e| e.into_inner());
    let now = Instant::now();
    m.retain(|_, (_, exp)| *exp > now);
    if m.len() < 100_000 {
        m.insert(c.clone(), (account, now + CHALLENGE_TTL));
    }
    c
}

/// Takes a challenge once; `Some(account)` it was issued for (None: a login challenge).
fn take_challenge(c: &[u8]) -> Option<Option<String>> {
    let mut m = challenges().lock().unwrap_or_else(|e| e.into_inner());
    m.remove(c).filter(|(_, exp)| *exp > Instant::now()).map(|(a, _)| a)
}

fn rp_id(state: &AppState) -> ApiResult<String> {
    state.cfg.passkey_rp_id.clone().ok_or_else(|| ApiError::new(StatusCode::SERVICE_UNAVAILABLE, "PASSKEYS_UNAVAILABLE", "this server offers no passkeys"))
}

/// Checks clientDataJSON: type, our challenge, an origin of our RP (its https
/// origin or an Android app's `android:apk-key-hash:`). Returns the challenge.
fn client_data(raw: &[u8], kind: &str, rp: &str) -> ApiResult<Vec<u8>> {
    let v: Value = serde_json::from_slice(raw).map_err(|_| ApiError::bad_request("client data is not JSON"))?;
    if v["type"] != kind {
        return Err(ApiError::bad_request("wrong client data type"));
    }
    let origin = v["origin"].as_str().unwrap_or("");
    if !(origin == format!("https://{rp}") || origin.starts_with("android:apk-key-hash:")) {
        return Err(ApiError::forbidden("PASSKEY_REFUSED", "origin not of this server"));
    }
    unb64u(v["challenge"].as_str().unwrap_or(""), "challenge")
}

/// A public key in SubjectPublicKeyInfo DER, checked for its algorithm.
fn check_key(spki: &[u8], alg: i64) -> ApiResult<()> {
    let ok = match alg {
        ES256 => {
            use p256::pkcs8::DecodePublicKey;
            p256::ecdsa::VerifyingKey::from_public_key_der(spki).is_ok()
        }
        EDDSA => ed25519_spki(spki).is_some(),
        _ => false,
    };
    if ok { Ok(()) } else { Err(ApiError::bad_request("public key must be ES256 (P-256) or EdDSA (Ed25519) SubjectPublicKeyInfo")) }
}

/// Ed25519 SubjectPublicKeyInfo (RFC 8410): a fixed 12-byte header and the key.
fn ed25519_spki(spki: &[u8]) -> Option<[u8; 32]> {
    const HEAD: [u8; 12] = [0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00];
    (spki.len() == 44 && spki[..12] == HEAD).then(|| spki[12..].try_into().expect("32 bytes"))
}

/// Verifies an assertion signature over `authData || SHA-256(clientData)`.
pub fn verify_assertion(spki: &[u8], alg: i64, auth_data: &[u8], client: &[u8], sig: &[u8]) -> bool {
    let mut msg = auth_data.to_vec();
    msg.extend_from_slice(&Sha256::digest(client));
    match alg {
        ES256 => {
            use p256::ecdsa::signature::Verifier;
            use p256::pkcs8::DecodePublicKey;
            let (Ok(k), Ok(s)) = (p256::ecdsa::VerifyingKey::from_public_key_der(spki), p256::ecdsa::Signature::from_der(sig)) else { return false };
            k.verify(&msg, &s).is_ok()
        }
        EDDSA => {
            let Some(k) = ed25519_spki(spki).and_then(|k| ed25519_dalek::VerifyingKey::from_bytes(&k).ok()) else { return false };
            let Ok(s) = <[u8; 64]>::try_from(sig) else { return false };
            k.verify_strict(&msg, &ed25519_dalek::Signature::from_bytes(&s)).is_ok()
        }
        _ => false,
    }
}

/// `GET /v1/passkeys/options` — a registration challenge for my account.
pub async fn options(State(state): State<AppState>, req: Signed<NoBody>) -> ApiResult<Json<Value>> {
    req.device.refuse_bot()?;
    let rp = rp_id(&state)?;
    let c = new_challenge(Some(req.device.account_id.clone()));
    Ok(Json(json!({ "rp_id": rp, "challenge": b64u(&c), "user_id": b64u(req.device.account_id.as_bytes()) })))
}

#[derive(Deserialize)]
pub struct AddReq {
    /// The credential id (base64url).
    pub id: String,
    /// SubjectPublicKeyInfo DER (base64url).
    pub public_key: String,
    pub alg: i64,
    /// clientDataJSON as signed (base64url).
    pub client_data: String,
    #[serde(default)]
    pub name: String,
}
json_body!(AddReq, |_cfg| 8 * 1024);

/// `POST /v1/passkeys` — adds a passkey made for the challenge of `options`.
pub async fn add(State(state): State<AppState>, req: Signed<AddReq>) -> ApiResult<Json<Value>> {
    req.device.refuse_bot()?;
    let rp = rp_id(&state)?;
    let b = &req.body;
    let id = unb64u(&b.id, "id")?;
    if id.is_empty() || id.len() > 1023 {
        return Err(ApiError::bad_request("credential id size"));
    }
    let key = unb64u(&b.public_key, "public_key")?;
    check_key(&key, b.alg)?;
    let c = client_data(&unb64u(&b.client_data, "client_data")?, "webauthn.create", &rp)?;
    if take_challenge(&c) != Some(Some(req.device.account_id.clone())) {
        return Err(ApiError::forbidden("PASSKEY_REFUSED", "unknown or expired challenge"));
    }
    let name: String = b.name.trim().chars().take(64).collect();
    let mut tx = state.db.begin_with("BEGIN IMMEDIATE").await?;
    let n: i64 = sqlx::query("SELECT COUNT(*) AS n FROM passkeys WHERE account_id = ?").bind(&req.device.account_id).fetch_one(&mut *tx).await?.try_get("n")?;
    if n >= MAX_PER_ACCOUNT {
        return Err(ApiError::limit_exceeded("too many passkeys"));
    }
    let r = sqlx::query("INSERT INTO passkeys (id, account_id, public_key, alg, name, created_day, sign_count) VALUES (?, ?, ?, ?, ?, ?, 0)")
        .bind(b64u(&id))
        .bind(&req.device.account_id)
        .bind(&key)
        .bind(b.alg)
        .bind(&name)
        .bind(today())
        .execute(&mut *tx)
        .await;
    if let Err(e) = &r {
        if e.as_database_error().is_some_and(|d| d.is_unique_violation()) {
            return Err(ApiError::new(StatusCode::CONFLICT, "ALREADY_EXISTS", "this passkey is registered"));
        }
    }
    r?;
    tx.commit().await?;
    Ok(Json(json!({ "id": b64u(&id) })))
}

/// `GET /v1/passkeys` — my account's passkeys.
pub async fn list(State(state): State<AppState>, req: Signed<NoBody>) -> ApiResult<Json<Value>> {
    req.device.refuse_bot()?;
    let rows = sqlx::query("SELECT id, name, created_day, last_used_day FROM passkeys WHERE account_id = ? ORDER BY created_day, id")
        .bind(&req.device.account_id)
        .fetch_all(&state.db)
        .await?;
    let items: Vec<Value> = rows
        .iter()
        .map(|r| json!({ "id": r.get::<String, _>("id"), "name": r.get::<String, _>("name"), "created_day": r.get::<i64, _>("created_day"), "last_used_day": r.get::<Option<i64>, _>("last_used_day") }))
        .collect();
    Ok(Json(json!({ "passkeys": items, "available": state.cfg.passkey_rp_id.is_some() })))
}

/// `DELETE /v1/passkeys/{id}`.
pub async fn delete(State(state): State<AppState>, Path(id): Path<String>, req: Signed<NoBody>) -> ApiResult<Json<Value>> {
    req.device.refuse_bot()?;
    let n = sqlx::query("DELETE FROM passkeys WHERE id = ? AND account_id = ?").bind(&id).bind(&req.device.account_id).execute(&state.db).await?.rows_affected();
    if n == 0 {
        return Err(ApiError::not_found("no such passkey"));
    }
    Ok(Json(json!({ "removed": id })))
}

/// `POST /v1/passkeys/login/options` — public, per-IP limited: a login challenge.
pub async fn login_options(State(state): State<AppState>, ConnectInfo(peer): ConnectInfo<SocketAddr>, headers: HeaderMap) -> ApiResult<Json<Value>> {
    state.rate_signup(state.client_ip(&headers, peer))?;
    let rp = rp_id(&state)?;
    Ok(Json(json!({ "rp_id": rp, "challenge": b64u(&new_challenge(None)) })))
}

#[derive(Deserialize)]
pub struct LoginReq {
    pub id: String,
    pub authenticator_data: String,
    pub client_data: String,
    pub signature: String,
    /// The new device's request key; the request is signed with it.
    pub auth_pub: String,
    pub pow_nonce: u64,
}

/// `POST /v1/passkeys/login` — a new device joins the account of this
/// passkey. Unauthenticated like recovery (proof of work, per-IP limit),
/// signed by the new key, authorised by the passkey assertion.
pub async fn login(State(state): State<AppState>, ConnectInfo(peer): ConnectInfo<SocketAddr>, req: Request) -> ApiResult<(StatusCode, Json<Value>)> {
    let rp = rp_id(&state)?;
    let ip = state.client_ip(req.headers(), peer);
    state.rate_signup(ip)?;
    let auth = AuthHeaders::parse(req.headers(), false)?;
    if auth.device.is_some() {
        return Err(ApiError::bad_request("a passkey login must not carry a device id"));
    }
    let (parts, bytes) = read_body(req, 8 * 1024).await?;
    let body: LoginReq = parse_json(&bytes)?;
    let (key, raw) = parse_public_key(&body.auth_pub)?;
    if !pow_ok(&raw, body.pow_nonce, state.cfg.pow_bits) {
        return Err(ApiError::new(StatusCode::BAD_REQUEST, "POW_INVALID", "proof-of-work too weak"));
    }
    auth.verify(&state, &key, &parts.method, &parts.uri, &bytes)?;
    let refused = || ApiError::forbidden("PASSKEY_REFUSED", "unknown passkey or a wrong assertion");
    let client = unb64u(&body.client_data, "client_data")?;
    let c = client_data(&client, "webauthn.get", &rp)?;
    if take_challenge(&c) != Some(None) {
        return Err(refused());
    }
    let ad = unb64u(&body.authenticator_data, "authenticator_data")?;
    if ad.len() < 37 || ad[..32] != Sha256::digest(rp.as_bytes())[..] || ad[32] & 0x01 == 0 {
        return Err(refused());
    }
    let count = u32::from_be_bytes(ad[33..37].try_into().expect("4 bytes")) as i64;
    let sig = unb64u(&body.signature, "signature")?;
    let mut tx = state.db.begin_with("BEGIN IMMEDIATE").await?;
    let row = sqlx::query("SELECT account_id, public_key, alg, sign_count FROM passkeys WHERE id = ?").bind(&body.id).fetch_optional(&mut *tx).await?.ok_or_else(refused)?;
    let account: String = row.try_get("account_id")?;
    let spki: Vec<u8> = row.try_get("public_key")?;
    let alg: i64 = row.try_get("alg")?;
    let stored: i64 = row.try_get("sign_count")?;
    if !verify_assertion(&spki, alg, &ad, &client, &sig) {
        return Err(refused());
    }
    // A counter that does not grow means a cloned authenticator (WebAuthn 6.1.1); synced passkeys send 0.
    if (count != 0 || stored != 0) && count <= stored {
        return Err(ApiError::forbidden("PASSKEY_REFUSED", "signature counter went back"));
    }
    sqlx::query("UPDATE passkeys SET sign_count = ?, last_used_day = ? WHERE id = ?").bind(count).bind(today()).bind(&body.id).execute(&mut *tx).await?;
    let n: i64 = sqlx::query("SELECT COUNT(*) AS n FROM devices WHERE account_id = ?").bind(&account).fetch_one(&mut *tx).await?.try_get("n")?;
    if n >= state.cfg.max_devices_per_account as i64 {
        return Err(ApiError::limit_exceeded("device limit reached"));
    }
    let device_id = new_id();
    let ins = sqlx::query("INSERT INTO devices (id, account_id, auth_pub, created_day) VALUES (?, ?, ?, ?)")
        .bind(&device_id)
        .bind(&account)
        .bind(&raw[..])
        .bind(today())
        .execute(&mut *tx)
        .await;
    if let Err(e) = &ins {
        if e.as_database_error().is_some_and(|d| d.is_unique_violation()) {
            return Err(ApiError::new(StatusCode::CONFLICT, "ALREADY_EXISTS", "this key is already registered"));
        }
    }
    ins?;
    tx.commit().await?;
    let _ = now_secs();
    Ok((StatusCode::CREATED, Json(json!({ "account_id": account, "device_id": device_id }))))
}
