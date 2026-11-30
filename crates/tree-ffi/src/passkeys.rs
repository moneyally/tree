//! Passkeys (`tree_client::passkeys`). Only type conversions.

use super::*;
use tree_client::passkeys::Assertion;

#[derive(Debug, Clone, uniffi::Record)]
pub struct PasskeyOptionsInfo {
    pub rp_id: String,
    pub challenge: String,
    pub user_id: Option<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct PasskeyRow {
    pub id: String,
    pub name: String,
    /// Unix seconds (start of the UTC day).
    pub created: i64,
    pub last_used: Option<i64>,
}

/// A passkey assertion as the platform gives it (base64url fields).
#[derive(Debug, Clone, uniffi::Record)]
pub struct PasskeyAssertion {
    pub id: String,
    pub authenticator_data: String,
    pub client_data: String,
    pub signature: String,
}

impl From<tree_client::passkeys::PasskeyOptions> for PasskeyOptionsInfo {
    fn from(o: tree_client::passkeys::PasskeyOptions) -> Self {
        PasskeyOptionsInfo { rp_id: o.rp_id, challenge: o.challenge, user_id: o.user_id }
    }
}

/// A login challenge from `server` (a new device, before it exists).
#[uniffi::export]
pub fn passkey_login_options(server: String) -> R<PasskeyOptionsInfo> {
    Ok(tree_client::passkeys::login_options(&server)?.into())
}

#[uniffi::export]
impl TreeSession {
    /// A new device for the account of the passkey that signed `assertion`.
    #[uniffi::constructor]
    pub fn login_with_passkey(path: String, passphrase: String, name: String, server: String, assertion: PasskeyAssertion, pow_bits: u32) -> R<std::sync::Arc<Self>> {
        let a = Assertion { id: assertion.id, authenticator_data: assertion.authenticator_data, client_data: assertion.client_data, signature: assertion.signature };
        Ok(Self::wrap(Session::login_with_passkey(&path, &passphrase, &name, &server, &a, pow_bits)?))
    }

    pub fn passkey_options(&self) -> R<PasskeyOptionsInfo> {
        Ok(self.s().passkey_options()?.into())
    }

    pub fn add_passkey(&self, id: String, public_key: String, alg: i64, client_data: String, name: String) -> R<()> {
        Ok(self.s().add_passkey(&id, &public_key, alg, &client_data, &name)?)
    }

    pub fn passkeys(&self) -> R<Vec<PasskeyRow>> {
        Ok(self.s().passkeys()?.into_iter().map(|p| PasskeyRow { id: p.id, name: p.name, created: p.created_day * 86400, last_used: p.last_used_day.map(|d| d * 86400) }).collect())
    }

    pub fn delete_passkey(&self, id: String) -> R<()> {
        Ok(self.s().delete_passkey(&id)?)
    }
}
