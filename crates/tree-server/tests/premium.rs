//! Secretgram Premium (docs/PARITY.md 14): the public key, the operator
//! grant, the signed status (checked here from the documented format),
//! purchases without a store, and the operator flag.

mod common;

use common::*;
use ed25519_dalek::{Signature, Verifier, VerifyingKey};
use reqwest::{Method, StatusCode};
use serde_json::{json, Value};

fn code(v: &Value) -> &str {
    v["code"].as_str().unwrap_or("")
}

/// "tree/premium/v1" || len(account) u32 || account || until i64, big-endian.
fn signed(account: &str, until: i64) -> Vec<u8> {
    let mut m = b"tree/premium/v1".to_vec();
    m.extend_from_slice(&(account.len() as u32).to_be_bytes());
    m.extend_from_slice(account.as_bytes());
    m.extend_from_slice(&until.to_be_bytes());
    m
}

async fn grant(api: &Api, token: Option<&str>, account: &str, until: i64) -> (StatusCode, Value) {
    let mut rb = api.http.post(api.url(&format!("/v1/accounts/{account}/premium"))).json(&json!({ "until": until }));
    if let Some(t) = token {
        rb = rb.header("X-Tree-Admin", t);
    }
    decode(rb.send().await.unwrap()).await
}

#[tokio::test]
async fn premium_is_granted_signed_and_checked() {
    let ts = boot(|_| {}).await;
    let api = &ts.api;
    let alice = api.signup().await;
    let bob = api.signup().await;

    // The key is public and stays the same.
    let (st, k) = decode(api.http.get(api.url("/v1/premium/key")).send().await.unwrap()).await;
    assert_eq!(st, StatusCode::OK);
    let key_bytes: [u8; 32] = unb64(k["key"].as_str().unwrap()).try_into().unwrap();
    let key = VerifyingKey::from_bytes(&key_bytes).unwrap();
    let (_, k2) = decode(api.http.get(api.url("/v1/premium/key")).send().await.unwrap()).await;
    assert_eq!(k, k2);

    // Nobody is premium at first.
    let (st, v) = api.call(&alice, Method::GET, "/v1/premium", None).await;
    assert_eq!((st, v["until"].as_i64()), (StatusCode::OK, Some(0)));
    assert!(v["sig"].is_null());

    // Only the operator grants.
    let until = now() + 30 * 86400;
    assert_eq!(grant(api, None, &alice.account_id, until).await.0, StatusCode::UNAUTHORIZED);
    assert_eq!(grant(api, Some("wrong"), &alice.account_id, until).await.0, StatusCode::UNAUTHORIZED);
    assert_eq!(grant(api, Some(ADMIN_TOKEN), "AAAAAAAAAAAAAAAAAAAAAA", until).await.0, StatusCode::NOT_FOUND);
    let (st, _) = grant(api, Some(ADMIN_TOKEN), &alice.account_id, until).await;
    assert_eq!(st, StatusCode::OK);

    // Alice gets a signature others can check; it does not fit Bob or another date.
    let (st, v) = api.call(&alice, Method::GET, "/v1/premium", None).await;
    assert_eq!((st, v["until"].as_i64()), (StatusCode::OK, Some(until)));
    let sig = Signature::from_slice(&unb64(v["sig"].as_str().unwrap())).unwrap();
    assert!(key.verify(&signed(&alice.account_id, until), &sig).is_ok());
    assert!(key.verify(&signed(&bob.account_id, until), &sig).is_err());
    assert!(key.verify(&signed(&alice.account_id, until + 1), &sig).is_err());
    let (_, v) = api.call(&bob, Method::GET, "/v1/premium", None).await;
    assert_eq!(v["until"].as_i64(), Some(0));

    // An ended subscription gives no signature.
    grant(api, Some(ADMIN_TOKEN), &alice.account_id, now() - 10).await;
    let (_, v) = api.call(&alice, Method::GET, "/v1/premium", None).await;
    assert_eq!(v["until"].as_i64(), Some(0));
    grant(api, Some(ADMIN_TOKEN), &alice.account_id, 0).await;
    let (_, v) = api.call(&alice, Method::GET, "/v1/premium", None).await;
    assert_eq!(v["until"].as_i64(), Some(0));

    // No store is wired yet.
    let (st, v) = api.call(&alice, Method::POST, "/v1/premium/purchase", Some(json!({ "store": "play", "receipt": "x" }))).await;
    assert_eq!((st, code(&v)), (StatusCode::NOT_IMPLEMENTED, "PAYMENTS_NOT_CONFIGURED"));

    // Released by the operator: locked (the key stays readable).
    tree_server::features::set_applied(&ts.server.state.db, "server.premium", false).await.unwrap();
    let (st, v) = api.call(&alice, Method::GET, "/v1/premium", None).await;
    assert_eq!((st, code(&v)), (StatusCode::FORBIDDEN, "LOCKED_BY_SERVER"));
    assert_eq!(decode(api.http.get(api.url("/v1/premium/key")).send().await.unwrap()).await.0, StatusCode::OK);
    ts.stop().await;
}
