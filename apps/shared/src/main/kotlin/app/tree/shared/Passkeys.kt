package app.tree.shared

import kotlinx.coroutines.withContext
import uniffi.tree_ffi.PasskeyAssertion
import uniffi.tree_ffi.PasskeyOptionsInfo
import uniffi.tree_ffi.PasskeyRow
import uniffi.tree_ffi.TreeSession

/** A passkey the platform made (WebAuthn registration, fields base64url). */
data class CreatedPasskey(val id: String, val publicKey: String, val alg: Long, val clientData: String, val name: String)

/**
 * The system's passkey manager (Android Credential Manager). Null on platforms without one:
 * the reference shows its Passkeys row only where the system supports them
 * (PrivacySettingsActivity.java:732, SDK 28+ and SUPPORTS_PASSKEYS).
 */
interface PasskeyProvider {
    /** Makes a passkey; null when cancelled. Throws [NoPasskeyApp] without a provider (PasskeyNoOptionsTitle). */
    suspend fun create(o: PasskeyOptionsInfo, userName: String): CreatedPasskey?
    /** Signs a login challenge; null when cancelled. */
    suspend fun get(o: PasskeyOptionsInfo): PasskeyAssertion?
}

class NoPasskeyApp : Exception("no passkey provider")

/** Passkeys of this account (reference PasskeysActivity), through the server's WebAuthn check (passkeys.rs). */
class Passkeys(private val model: AppModel) {
    suspend fun list(): List<PasskeyRow>? = model.call { it.passkeys() }

    /** "Add Passkey": a challenge, the platform's passkey, then the server checks and keeps its public key. */
    suspend fun add(p: PasskeyProvider): Boolean {
        val o = model.call { it.passkeyOptions() } ?: return false
        val c = p.create(o, model.state.value.name) ?: return false
        return model.call { it.addPasskey(c.id, c.publicKey, c.alg, c.clientData, c.name) } != null
    }

    suspend fun delete(id: String): Boolean = model.call { it.deletePasskey(id) } != null
}

/** A new device logs in with a passkey (StartTextPasskey "log in using passkey"). */
suspend fun AppModel.loginWithPasskey(p: PasskeyProvider, path: String, passphrase: String, name: String, server: String, powBits: UInt = 20u): Boolean {
    val o = try { withContext(io) { uniffi.tree_ffi.passkeyLoginOptions(server.trim()) } } catch (e: uniffi.tree_ffi.TreeException) { showError(e); return false }
    val a = p.get(o) ?: return false
    botPowBits = powBits
    return signIn(path) { TreeSession.loginWithPasskey(path, passphrase, name, server.trim(), a, powBits) }
}
