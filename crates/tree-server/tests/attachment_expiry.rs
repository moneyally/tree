//! Attachments with their own expiry and an early-delete token (stories,
//! PROTOCOL.md 8.17): the purge deletes them at their expiry, the token's
//! holder deletes them early, nobody else can, and the server keeps no
//! uploader.

mod common;

use common::*;
use reqwest::{Method, StatusCode};
use serde_json::json;
use sha2::{Digest, Sha256};

async fn upload(api: &Api, dev: &Device, body: serde_json::Value) -> (StatusCode, String) {
    let (st, v) = api.call(dev, Method::POST, "/v1/uploads", Some(body)).await;
    if st != StatusCode::CREATED {
        return (st, String::new());
    }
    let id = v["id"].as_str().unwrap().to_string();
    let mut s = Signed::new(Method::PUT, &format!("/v1/uploads/{id}/0"), Some(&dev.device_id), None);
    s.body = vec![9u8; 1072];
    let (st, v) = api.send(&s, &dev.key).await;
    assert_eq!(st, StatusCode::OK, "{v}");
    assert_eq!(v["complete"], true);
    (StatusCode::CREATED, id)
}

#[tokio::test]
async fn expiry_and_delete_token() {
    let ts = boot(|_| {}).await;
    let alice = ts.api.signup().await;
    let bob = ts.api.signup().await;
    let token = random::<32>();
    let sha = hex::encode(Sha256::digest(token));

    // Out of range expiries and malformed hashes are refused.
    for bad in [json!({ "size": 1072, "expires_in": 60 }), json!({ "size": 1072, "expires_in": 400 * 86400 }), json!({ "size": 1072, "delete_sha256": "abcd" })] {
        assert_eq!(upload(&ts.api, &alice, bad).await.0, StatusCode::BAD_REQUEST);
    }

    let (_, id) = upload(&ts.api, &alice, json!({ "size": 1072, "expires_in": 6 * 3600, "delete_sha256": sha })).await;
    let (_, other) = upload(&ts.api, &alice, json!({ "size": 1072, "expires_in": 6 * 3600, "delete_sha256": sha })).await;
    let (_, plain) = upload(&ts.api, &alice, json!({ "size": 1072 })).await;
    // The rows hold no uploader.
    let cols: Vec<String> = sqlx::query_scalar("SELECT name FROM pragma_table_info('attachments')").fetch_all(&ts.server.state.db).await.unwrap();
    assert!(!cols.iter().any(|c| c.contains("device") || c.contains("account")), "{cols:?}");

    // Wrong token or none: 404 for everyone; the right token deletes it.
    let (st, _) = ts.api.call(&bob, Method::DELETE, &format!("/v1/attachments/{id}"), Some(json!({ "token": hex::encode(random::<32>()) }))).await;
    assert_eq!(st, StatusCode::NOT_FOUND);
    let (st, _) = ts.api.call(&bob, Method::DELETE, &format!("/v1/attachments/{plain}"), Some(json!({ "token": hex::encode(token) }))).await;
    assert_eq!(st, StatusCode::NOT_FOUND, "an attachment without a token cannot be deleted");
    let (st, _) = ts.api.call(&bob, Method::DELETE, &format!("/v1/attachments/{id}"), Some(json!({ "token": hex::encode(token) }))).await;
    assert_eq!(st, StatusCode::NO_CONTENT, "whoever holds the token");
    let (st, _) = ts.api.call(&bob, Method::GET, &format!("/v1/attachments/{id}"), None).await;
    assert_eq!(st, StatusCode::NOT_FOUND);
    assert!(!ts.dir.join("attachments").join(&id).exists());

    // The purge deletes the other one at its expiry, not before; the plain
    // one lives for the mailbox TTL.
    let state = &ts.server.state;
    tree_server::purge_expired(state, now() + 5 * 3600).await.unwrap();
    let (st, _) = ts.api.call(&bob, Method::GET, &format!("/v1/attachments/{other}"), None).await;
    assert_eq!(st, StatusCode::OK);
    tree_server::purge_expired(state, now() + 6 * 3600 + 120).await.unwrap();
    let (st, _) = ts.api.call(&bob, Method::GET, &format!("/v1/attachments/{other}"), None).await;
    assert_eq!(st, StatusCode::NOT_FOUND);
    assert!(!ts.dir.join("attachments").join(&other).exists());
    let (st, _) = ts.api.call(&bob, Method::GET, &format!("/v1/attachments/{plain}"), None).await;
    assert_eq!(st, StatusCode::OK);
    ts.stop().await;
}
