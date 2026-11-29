//! Two-step verification: the recovery password (`tree_client::recovery_password`).
//! Only type conversions.

use super::*;

/// This device's record of the recovery password.
#[derive(Debug, Clone, uniffi::Record)]
pub struct RecoveryPasswordInfo {
    pub hint: String,
    /// Time for "Do you remember your password?".
    pub due: bool,
}

/// What a new device learns from the phrase before recovering.
#[derive(Debug, Clone, uniffi::Record)]
pub struct PasswordHint {
    pub needed: bool,
    pub hint: String,
}

/// Asks `server` whether `phrase` needs a recovery password, and its hint (sealed under the phrase).
#[uniffi::export]
pub fn recovery_password_hint(server: String, phrase: String) -> R<PasswordHint> {
    let h = tree_client::recovery_password::password_hint(&server, &phrase)?;
    Ok(PasswordHint { needed: h.is_some(), hint: h.unwrap_or_default() })
}

#[uniffi::export]
impl TreeSession {
    /// A new device for the account behind the phrase and its recovery password.
    #[uniffi::constructor]
    #[allow(clippy::too_many_arguments)]
    pub fn recover_with_password(
        path: String,
        passphrase: String,
        name: String,
        server: String,
        phrase: String,
        password: Option<String>,
        revoke_others: bool,
        pow_bits: u32,
    ) -> R<std::sync::Arc<Self>> {
        Ok(Self::wrap(Session::recover_with_password(&path, &passphrase, &name, &server, &phrase, password.as_deref(), revoke_others, pow_bits)?))
    }

    pub fn recovery_password(&self) -> R<Option<RecoveryPasswordInfo>> {
        let s = self.s();
        let due = s.recovery_password_due()?;
        Ok(s.recovery_password()?.map(|r| RecoveryPasswordInfo { hint: r.hint, due }))
    }

    pub fn check_recovery_password(&self, password: String) -> R<bool> {
        Ok(self.s().check_recovery_password(&password)?)
    }

    pub fn recovery_password_remembered(&self) -> R<()> {
        Ok(self.s().recovery_password_remembered()?)
    }

    /// Sets / changes (`new`) or turns off (`new` null) the recovery password; needs the phrase.
    pub fn set_recovery_password(&self, phrase: String, current: Option<String>, new: Option<String>, hint: String) -> R<Recovery> {
        Ok(self.s().set_recovery_password(&phrase, current.as_deref(), new.as_deref(), &hint)?.into())
    }
}
