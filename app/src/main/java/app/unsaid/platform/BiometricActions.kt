package app.unsaid.platform

import androidx.fragment.app.FragmentActivity
import app.unsaid.AppContainer
import app.unsaid.security.SessionKeys

/**
 * Enrols biometric unlock: authenticates the user with the system prompt, then stores a Keystore-encrypted
 * copy of the master key. [onResult] gets false on cancel/failure; nothing is changed in that case.
 */
fun enableBiometric(activity: FragmentActivity, container: AppContainer, keys: SessionKeys, onResult: (Boolean) -> Unit) {
    val vault = container.biometric
    if (!vault.isAvailable()) { onResult(false); return }
    val cipher = try { vault.enrollCipher() } catch (e: Exception) { onResult(false); return }
    vault.prompt(
        activity, "Turn on biometric unlock", "Confirm it’s you", cipher,
        onSuccess = { c ->
            val master = keys.masterCopy()
            try {
                container.auth.saveBiometric(vault.seal(c, master))
                onResult(true)
            } catch (e: Exception) {
                vault.deleteKey(); onResult(false)
            } finally { master.fill(0) }
        },
        onFailure = { vault.deleteKey(); onResult(false) },
    )
}
