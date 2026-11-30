//! Passkeys (reference PasskeysActivity): WebAuthn credentials of the user's
//! password manager that let a new device join the account, like the
//! recovery phrase (server `passkeys.rs`). The platform makes and uses the
//! passkey (Android Credential Manager); this module talks to the server.
//! The server keeps only the credential's public key and name.

use reqwest::Method;
use serde_json::{json, Value};

use crate::api::Api;
use crate::{Error, Session};

/// What the platform needs to make or use a passkey.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PasskeyOptions {
    pub rp_id: String,
    /// base64url.
    pub challenge: String,
    /// base64url of the account id (registration only).
    pub user_id: Option<String>,
}

/// One passkey of the account.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PasskeyInfo {
    pub id: String,
    pub name: String,
    /// Days since 1970 (UTC).
    pub created_day: i64,
    pub last_used_day: Option<i64>,
}

/// A passkey assertion (WebAuthn `navigator.credentials.get`), fields base64url.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Assertion {
    pub id: String,
    pub authenticator_data: String,
    pub client_data: String,
    pub signature: String,
}

fn options(v: &Value) -> PasskeyOptions {
    let s = |k: &str| v[k].as_str().map(str::to_string);
    PasskeyOptions { rp_id: s("rp_id").unwrap_or_default(), challenge: s("challenge").unwrap_or_default(), user_id: s("user_id") }
}

/// A login challenge from `server` (before this device exists).
pub fn login_options(server: &str) -> Result<PasskeyOptions, Error> {
    Ok(options(&Api::new(server)?.public_post("/v1/passkeys/login/options")?))
}

impl Session {
    /// A registration challenge for this account.
    pub fn passkey_options(&self) -> Result<PasskeyOptions, Error> {
        Ok(options(&self.api.signed(&self.creds, Method::GET, "/v1/passkeys/options", None)?))
    }

    /// Registers the passkey the platform made: credential id, public key
    /// (SubjectPublicKeyInfo), its COSE algorithm and the client data it signed.
    pub fn add_passkey(&self, id: &str, public_key: &str, alg: i64, client_data: &str, name: &str) -> Result<(), Error> {
        let body = json!({ "id": id, "public_key": public_key, "alg": alg, "client_data": client_data, "name": name });
        self.api.signed(&self.creds, Method::POST, "/v1/passkeys", Some(&body))?;
        Ok(())
    }

    pub fn passkeys(&self) -> Result<Vec<PasskeyInfo>, Error> {
        let v = self.api.signed(&self.creds, Method::GET, "/v1/passkeys", None)?;
        Ok(v["passkeys"]
            .as_array()
            .map(|a| {
                a.iter()
                    .map(|p| PasskeyInfo {
                        id: p["id"].as_str().unwrap_or("").into(),
                        name: p["name"].as_str().unwrap_or("").into(),
                        created_day: p["created_day"].as_i64().unwrap_or(0),
                        last_used_day: p["last_used_day"].as_i64(),
                    })
                    .collect()
            })
            .unwrap_or_default())
    }

    pub fn delete_passkey(&self, id: &str) -> Result<(), Error> {
        self.api.signed(&self.creds, Method::DELETE, &format!("/v1/passkeys/{id}"), None)?;
        Ok(())
    }

    /// A new device for the account of the passkey that made `a` (over a
    /// challenge from [`login_options`]). Groups are not restored, as with recovery.
    pub fn login_with_passkey(path: &str, passphrase: &str, name: &str, server: &str, a: &Assertion, pow_bits: u32) -> Result<Self, Error> {
        Self::create_with(path, passphrase, name, server, |api, key| api.passkey_login(key, &a.id, &a.authenticator_data, &a.client_data, &a.signature, pow_bits))
    }
}
