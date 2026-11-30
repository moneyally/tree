//! Passkeys (server passkeys.rs, client passkeys.rs) with a software
//! WebAuthn authenticator (P-256, as a password manager makes them): add,
//! list, log in on a new device, refusals (wrong RP, reused challenge,
//! forged signature, counter going back), delete.

mod common;

use base64::Engine;
use common::Env;
use p256::ecdsa::signature::Signer;
use p256::pkcs8::EncodePublicKey;
use sha2::{Digest, Sha256};
use tree_client::passkeys::{login_options, Assertion};
use tree_client::{Error, Session};

fn b64u(b: &[u8]) -> String {
    base64::engine::general_purpose::URL_SAFE_NO_PAD.encode(b)
}

struct Authenticator {
    key: p256::ecdsa::SigningKey,
    id: Vec<u8>,
    count: u32,
}

impl Authenticator {
    fn new() -> Self {
        let mut seed = [7u8; 32];
        getrandom::getrandom(&mut seed).unwrap();
        Self { key: p256::ecdsa::SigningKey::from_slice(&seed).unwrap(), id: seed[..16].to_vec(), count: 0 }
    }

    fn client_data(kind: &str, challenge: &str, origin: &str) -> Vec<u8> {
        serde_json::json!({ "type": kind, "challenge": challenge, "origin": origin }).to_string().into_bytes()
    }

    fn assert(&mut self, rp: &str, challenge: &str, origin: &str) -> Assertion {
        self.count += 1;
        let mut ad = Sha256::digest(rp.as_bytes()).to_vec();
        ad.push(0x05); // user present + verified
        ad.extend_from_slice(&self.count.to_be_bytes());
        let cd = Self::client_data("webauthn.get", challenge, origin);
        let mut msg = ad.clone();
        msg.extend_from_slice(&Sha256::digest(&cd));
        let sig: p256::ecdsa::Signature = self.key.sign(&msg);
        Assertion { id: b64u(&self.id), authenticator_data: b64u(&ad), client_data: b64u(&cd), signature: b64u(sig.to_der().as_bytes()) }
    }
}

#[test]
fn passkeys_add_login_delete() {
    let off = Env::new("passkeys-off");
    let a = off.device("a");
    assert!(matches!(a.passkey_options(), Err(Error::Server { status: 503, .. })), "off unless the operator sets an RP id");

    let env = Env::with("passkeys", |c| { c.passkey_rp_id = Some("secretgram.example".into()); c.signup_burst = 100.0 });
    let alice = env.device("alice");
    let o = alice.passkey_options().unwrap();
    assert_eq!(o.rp_id, "secretgram.example");
    let mut auth = Authenticator::new();
    let spki = b64u(auth.key.verifying_key().to_public_key_der().unwrap().as_bytes());
    let origin = "android:apk-key-hash:abc";
    // A passkey made for another site's challenge or origin is refused.
    let evil = b64u(&Authenticator::client_data("webauthn.create", &o.challenge, "https://evil.example"));
    assert!(alice.add_passkey(&b64u(&auth.id), &spki, -7, &evil, "x").is_err());
    let o = alice.passkey_options().unwrap();
    let cd = b64u(&Authenticator::client_data("webauthn.create", &o.challenge, origin));
    alice.add_passkey(&b64u(&auth.id), &spki, -7, &cd, "Google Password Manager").unwrap();
    assert!(alice.add_passkey(&b64u(&auth.id), &spki, -7, &cd, "again").is_err(), "a challenge is used once");
    let list = alice.passkeys().unwrap();
    assert_eq!(list.len(), 1);
    assert_eq!(list[0].name, "Google Password Manager");
    assert_eq!(list[0].last_used_day, None);

    // A new device logs in with the passkey.
    let l = login_options(&env.url).unwrap();
    let ok = auth.assert("secretgram.example", &l.challenge, origin);
    let phone = Session::login_with_passkey(&env.profile("phone"), "pw", "alice", &env.url, &ok, 8).unwrap();
    assert_eq!(phone.account_id(), alice.account_id());
    assert!(alice.passkeys().unwrap()[0].last_used_day.is_some());
    // The same assertion again (its challenge is gone), another RP, a forged signature, a counter going back.
    assert!(Session::login_with_passkey(&env.profile("replay"), "pw", "x", &env.url, &ok, 8).is_err());
    let l = login_options(&env.url).unwrap();
    assert!(Session::login_with_passkey(&env.profile("rp"), "pw", "x", &env.url, &auth.assert("evil.example", &l.challenge, origin), 8).is_err());
    let l = login_options(&env.url).unwrap();
    let mut forged = auth.assert("secretgram.example", &l.challenge, origin);
    forged.signature = Authenticator::new().assert("secretgram.example", &l.challenge, origin).signature;
    assert!(Session::login_with_passkey(&env.profile("forged"), "pw", "x", &env.url, &forged, 8).is_err());
    auth.count = 0;
    let l = login_options(&env.url).unwrap();
    assert!(Session::login_with_passkey(&env.profile("clone"), "pw", "x", &env.url, &auth.assert("secretgram.example", &l.challenge, origin), 8).is_err(), "counter went back");

    // Deleted: it logs in no more.
    phone.delete_passkey(&list[0].id).unwrap();
    assert!(alice.passkeys().unwrap().is_empty());
    auth.count = 10;
    let l = login_options(&env.url).unwrap();
    assert!(Session::login_with_passkey(&env.profile("gone"), "pw", "x", &env.url, &auth.assert("secretgram.example", &l.challenge, origin), 8).is_err());
}
