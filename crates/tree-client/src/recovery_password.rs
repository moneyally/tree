//! Two-step verification (reference TwoStepVerificationActivity /
//! TwoStepVerificationSetupActivity), mapped to what protects a Secretgram
//! account: the recovery phrase is the "login code" of a new device, so the
//! password is added to the phrase (tree-core `recovery.rs`: Argon2id + HKDF).
//! With a password set, the phrase alone no longer recovers the account.
//!
//! * set / change / turn off: needs the recovery phrase (it is never stored)
//!   and, while a password is set, the current password, so the server
//!   accepts the new recovery key at once (signed by the current one);
//! * the hint is sealed under the phrase and kept on the server under the
//!   phrase's lookup id (`/v1/recovery/password`), so a new device with the
//!   phrase sees it; the server cannot read it;
//! * recovery email (reference `RecoveryEmail`): not offered — the server
//!   would learn an address tied to the account (⛔, docs/PARITY_SCREENS.md 8);
//! * forgotten password: a device still signed in makes a new recovery
//!   phrase without it; that change waits 7 days (`CHANGE_DELAY`), as the
//!   reference's password reset waits.
//!
//! This device keeps a verifier (Argon2id with its own random salt) inside
//! its encrypted profile, for "Enter your password" on this screen and the
//! occasional "Do you remember your password?" check.

use serde::{Deserialize, Serialize};
use tree_core::recovery::{Phrase, MAX_HINT};
use zeroize::Zeroizing;

use crate::api::{b64, unb64, Api};
use crate::{Error, RecoveryStatus, Session};

const K_PASSWORD: &str = "recovery/password";
/// How often the app asks "Do you remember your password?" (the reference's
/// server sends VALIDATE_PASSWORD on its own schedule; not in its source).
pub const CHECK_EVERY: i64 = 30 * 86400;

/// This device's record of the recovery password.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PasswordRecord {
    pub hint: String,
    salt: String,
    hash: String,
    /// When the password was last entered correctly here (unix seconds).
    pub checked_at: i64,
}

fn stretch(password: &str, salt: &[u8]) -> Result<Zeroizing<[u8; 32]>, Error> {
    let p = tree_core::storage::KdfParams::MIN;
    let params = argon2::Params::new(p.memory_kib, p.iterations, 1, Some(32)).map_err(|e| Error::Protocol(e.to_string()))?;
    let mut out = Zeroizing::new([0u8; 32]);
    argon2::Argon2::new(argon2::Algorithm::Argon2id, argon2::Version::V0x13, params)
        .hash_password_into(password.as_bytes(), salt, out.as_mut())
        .map_err(|e| Error::Protocol(e.to_string()))?;
    Ok(out)
}

impl PasswordRecord {
    fn new(password: &str, hint: &str) -> Result<Self, Error> {
        let mut salt = [0u8; 16];
        getrandom::getrandom(&mut salt).map_err(|e| Error::Protocol(e.to_string()))?;
        let hash = stretch(password, &salt)?;
        Ok(PasswordRecord { hint: hint.to_string(), salt: b64(&salt), hash: b64(hash.as_ref()), checked_at: crate::messages::now() })
    }

    fn matches(&self, password: &str) -> Result<bool, Error> {
        use subtle::ConstantTimeEq;
        let got = stretch(password, &unb64(&self.salt)?)?;
        Ok(bool::from(got.as_ref().ct_eq(unb64(&self.hash)?.as_slice())))
    }
}

/// What a new device learns before recovering: `None` (the phrase alone
/// recovers) or `Some(hint)` (a password is needed; the hint may be empty).
pub fn password_hint(server: &str, phrase: &str) -> Result<Option<String>, Error> {
    let p = Phrase::parse(phrase)?;
    let Some(sealed) = Api::new(server)?.recovery_password_hint(&p.password_lookup())? else { return Ok(None) };
    Ok(Some(p.open_hint(&sealed)?))
}

impl Session {
    /// This device's record: `Some` while a recovery password is set.
    pub fn recovery_password(&self) -> Result<Option<PasswordRecord>, Error> {
        Ok(self.client.app_data(K_PASSWORD)?.and_then(|b| serde_json::from_slice(&b).ok()))
    }

    /// Checks a password against this device's verifier (no network).
    pub fn check_recovery_password(&self, password: &str) -> Result<bool, Error> {
        let Some(mut r) = self.recovery_password()? else { return Ok(false) };
        let ok = r.matches(password)?;
        if ok {
            r.checked_at = crate::messages::now();
            self.client.set_app_data(K_PASSWORD, Some(&serde_json::to_vec(&r).expect("JSON")))?;
        }
        Ok(ok)
    }

    /// Time to ask "Do you remember your password?" (YourPasswordHeader card).
    pub fn recovery_password_due(&self) -> Result<bool, Error> {
        Ok(self.recovery_password()?.is_some_and(|r| crate::messages::now() - r.checked_at >= CHECK_EVERY))
    }

    /// "Yes, I remember": the card goes away until the next check.
    pub fn recovery_password_remembered(&self) -> Result<(), Error> {
        if let Some(mut r) = self.recovery_password()? {
            r.checked_at = crate::messages::now();
            self.client.set_app_data(K_PASSWORD, Some(&serde_json::to_vec(&r).expect("JSON")))?;
        }
        Ok(())
    }

    /// Sets, changes (`new` Some) or turns off (`new` None) the recovery
    /// password. `phrase`: the account's recovery phrase; `current`: the
    /// password now (None when there is none). The new recovery key is
    /// signed by the current one, so the change is immediate.
    pub fn set_recovery_password(&self, phrase: &str, current: Option<&str>, new: Option<&str>, hint: &str) -> Result<RecoveryStatus, Error> {
        if hint.chars().count() > MAX_HINT {
            return Err(Error::Usage(format!("hint longer than {MAX_HINT} characters")));
        }
        if let (Some(n), false) = (new, hint.is_empty()) {
            if n == hint {
                // TwoStepVerificationSetupActivity: PasswordAsHintError.
                return Err(Error::Usage("PASSWORD_AS_HINT".into()));
            }
        }
        let p = Phrase::parse(phrase)?;
        let account = self.account_id();
        let old = p.recovery_key_with(current)?;
        let next = p.recovery_key_with(new)?;
        let cur = old.sign_change(account, Some(&next.public_key()));
        let v = self.api.recovery_apply(&self.creds, &next.public_key(), &next.sign_set(account), Some(&cur)).map_err(|e| match e {
            Error::Server { status: 403, .. } => Error::Usage("WRONG_PHRASE_OR_PASSWORD".into()),
            e => e,
        })?;
        let st = RecoveryStatus::from_json(&v);
        self.record_recovery(&st)?;
        match new {
            Some(n) => {
                self.api.recovery_password_set(&self.creds, &p.password_lookup(), &p.seal_hint(hint)?)?;
                let rec = PasswordRecord::new(n, hint)?;
                self.client.set_app_data(K_PASSWORD, Some(&serde_json::to_vec(&rec).expect("JSON")))?;
            }
            None => self.forget_recovery_password()?,
        }
        Ok(st)
    }

    /// Drops the password record here and on the server (a new phrase without one).
    pub(crate) fn forget_recovery_password(&self) -> Result<(), Error> {
        self.api.recovery_password_clear(&self.creds)?;
        self.client.set_app_data(K_PASSWORD, None)?;
        Ok(())
    }

    /// A new device for the account behind `phrase` and its recovery
    /// password (see [`password_hint`] for whether one is needed).
    #[allow(clippy::too_many_arguments)]
    pub fn recover_with_password(
        path: &str,
        passphrase: &str,
        name: &str,
        server: &str,
        phrase: &str,
        password: Option<&str>,
        revoke_others: bool,
        pow_bits: u32,
    ) -> Result<Self, Error> {
        let p = Phrase::parse(phrase)?;
        let rk = p.recovery_key_with(password)?;
        let s = Self::create_with(path, passphrase, name, server, |api, key| {
            let ts = crate::messages::now();
            let sig = rk.sign_recovery(&key.verifying_key().to_bytes(), revoke_others, ts);
            api.recover(key, &rk.public_key(), &sig, ts, revoke_others, pow_bits)
        })?;
        // This device knows the password now: it may change it later.
        if let (Some(pw), Ok(Some(sealed))) = (password, s.api.recovery_password_hint(&p.password_lookup())) {
            let hint = p.open_hint(&sealed).unwrap_or_default();
            let rec = PasswordRecord::new(pw, &hint)?;
            s.client.set_app_data(K_PASSWORD, Some(&serde_json::to_vec(&rec).expect("JSON")))?;
        }
        Ok(s)
    }
}
