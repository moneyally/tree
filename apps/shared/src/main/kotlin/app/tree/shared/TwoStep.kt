package app.tree.shared

import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.update
import uniffi.tree_ffi.PasswordHint
import uniffi.tree_ffi.RecoveryPasswordInfo
import uniffi.tree_ffi.TreeSession

/**
 * Two-step verification (reference TwoStepVerificationActivity / TwoStepVerificationSetupActivity),
 * mapped to Secretgram: the recovery phrase is how a new device logs in, so the password is added
 * to the phrase (tree-client recovery_password.rs: Argon2id + HKDF, hint sealed with AES-GCM under
 * the phrase). Setting, changing and turning it off need the recovery phrase; a recovery email is
 * not offered (the server would learn it).
 */
class TwoStep(private val model: AppModel) {
    /** This device's record: null while no password is set. */
    suspend fun info(): RecoveryPasswordInfo? = model.call { it.recoveryPassword() }

    suspend fun check(password: String): Boolean = model.call { it.checkRecoveryPassword(password) } ?: false

    suspend fun remembered() { model.call { it.recoveryPasswordRemembered() } }

    /** Sets / changes ([new]) or turns off ([new] null). Returns false with the model's error on failure. */
    suspend fun set(phrase: String, current: String?, new: String?, hint: String): Boolean =
        model.call { it.setRecoveryPassword(phrase.trim(), current, new, hint.trim()) } != null

    companion object {
        /** Before recovering on a new device: does this phrase need a password, and its hint. */
        suspend fun hint(model: AppModel, server: String, phrase: String): PasswordHint? = try {
            withContext(model.io) { uniffi.tree_ffi.recoveryPasswordHint(server.trim(), phrase.trim()) }
        } catch (e: uniffi.tree_ffi.TreeException) { model.showError(e); null }
    }
}

/** A new device for the account behind a recovery phrase (and its recovery password). */
suspend fun AppModel.recoverAccount(path: String, passphrase: String, name: String, server: String, phrase: String, password: String?, revokeOthers: Boolean = false, powBits: UInt = 20u): Boolean {
    botPowBits = powBits
    return signIn(path) { TreeSession.recoverWithPassword(path, passphrase, name, server.trim(), phrase.trim(), password, revokeOthers, powBits) }
}
