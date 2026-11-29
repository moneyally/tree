package app.tree.android

import android.app.Activity
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PublicKeyCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.CreateCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import app.tree.shared.CreatedPasskey
import app.tree.shared.NoPasskeyApp
import app.tree.shared.PasskeyProvider
import org.json.JSONArray
import org.json.JSONObject
import uniffi.tree_ffi.PasskeyAssertion
import uniffi.tree_ffi.PasskeyOptionsInfo

/**
 * The system's passkey manager (androidx.credentials, WebAuthn JSON). Registration asks for
 * ES256 or EdDSA with no attestation and a resident key; the response's `publicKey`
 * (SubjectPublicKeyInfo) and `clientDataJSON` go to the server, which checks them
 * (tree-server passkeys.rs). Not compiled in this container (no Android SDK).
 */
class AndroidPasskeys(private val activity: Activity) : PasskeyProvider {
    private val cm = CredentialManager.create(activity)

    override suspend fun create(o: PasskeyOptionsInfo, userName: String): CreatedPasskey? {
        val req = JSONObject()
            .put("challenge", o.challenge)
            .put("rp", JSONObject().put("id", o.rpId).put("name", "Secretgram"))
            .put("user", JSONObject().put("id", o.userId ?: "").put("name", userName.ifBlank { "Secretgram" }).put("displayName", userName.ifBlank { "Secretgram" }))
            .put("pubKeyCredParams", JSONArray().put(JSONObject().put("type", "public-key").put("alg", -7)).put(JSONObject().put("type", "public-key").put("alg", -8)))
            .put("attestation", "none")
            .put("authenticatorSelection", JSONObject().put("residentKey", "required").put("userVerification", "required"))
        val r = try {
            cm.createCredential(activity, CreatePublicKeyCredentialRequest(req.toString())) as CreatePublicKeyCredentialResponse
        } catch (_: CreateCredentialCancellationException) { return null } catch (_: CreateCredentialProviderConfigurationException) { throw NoPasskeyApp() }
        val j = JSONObject(r.registrationResponseJson)
        val resp = j.getJSONObject("response")
        return CreatedPasskey(
            id = j.getString("id"),
            publicKey = resp.getString("publicKey"),
            alg = resp.optLong("publicKeyAlgorithm", -7),
            clientData = resp.getString("clientDataJSON"),
            name = j.optJSONObject("clientExtensionResults")?.optJSONObject("credProps")?.optString("authenticatorDisplayName").orEmpty(),
        )
    }

    override suspend fun get(o: PasskeyOptionsInfo): PasskeyAssertion? {
        val req = JSONObject().put("challenge", o.challenge).put("rpId", o.rpId).put("userVerification", "required")
        val r = try {
            cm.getCredential(activity, GetCredentialRequest(listOf(GetPublicKeyCredentialOption(req.toString()))))
        } catch (_: GetCredentialCancellationException) { return null } catch (_: NoCredentialException) { throw NoPasskeyApp() }
        val c = r.credential as? PublicKeyCredential ?: return null
        val j = JSONObject(c.authenticationResponseJson)
        val resp = j.getJSONObject("response")
        return PasskeyAssertion(j.getString("id"), resp.getString("authenticatorData"), resp.getString("clientDataJSON"), resp.getString("signature"))
    }
}
