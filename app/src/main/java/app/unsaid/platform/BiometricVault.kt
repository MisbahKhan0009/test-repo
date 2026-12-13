package app.unsaid.platform

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import app.unsaid.security.AuthenticationFailedException
import app.unsaid.security.BiometricBlob
import app.unsaid.security.Crypto
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Optional biometric unlock. A *copy* of the master key is encrypted with an Android Keystore key that
 * requires strong-biometric authentication for every use and is invalidated by new enrolments. If it is
 * invalidated the passcode still works (the passcode-wrapped master key is untouched).
 */
class BiometricVault(private val context: Context) {
    private val alias = "unsaid_bio_v1"

    fun isAvailable(): Boolean =
        BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS

    private fun ks() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    fun deleteKey() { runCatching { ks().deleteEntry(alias) } }

    /** Creates a fresh key and returns a cipher in ENCRYPT mode, to be unlocked by BiometricPrompt. */
    fun enrollCipher(): Cipher {
        deleteKey()
        val b = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
        if (Build.VERSION.SDK_INT >= 30) b.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        else @Suppress("DEPRECATION") b.setUserAuthenticationValidityDurationSeconds(-1)
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply { init(b.build()) }.generateKey()
        return Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, ks().getKey(alias, null) as SecretKey) }
    }

    fun seal(cipher: Cipher, master: ByteArray) = BiometricBlob(cipher.iv, cipher.doFinal(master))

    /** Cipher for decrypting [blob], or null if the key is gone/invalidated (caller falls back to passcode). */
    fun unlockCipher(blob: BiometricBlob): Cipher? = try {
        val key = ks().getKey(alias, null) as? SecretKey ?: return null
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(Crypto.TAG_BITS, blob.iv)) }
    } catch (e: KeyPermanentlyInvalidatedException) { deleteKey(); null
    } catch (e: Exception) { null }

    fun open(cipher: Cipher, blob: BiometricBlob): ByteArray = try {
        cipher.doFinal(blob.blob)
    } catch (e: java.security.GeneralSecurityException) { throw AuthenticationFailedException(e) }

    /** Shows the system biometric prompt bound to [cipher]. */
    fun prompt(
        activity: FragmentActivity, title: String, subtitle: String?, cipher: Cipher,
        onSuccess: (Cipher) -> Unit, onFailure: (cancelled: Boolean) -> Unit,
    ) {
        val p = BiometricPrompt(
            activity, ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    result.cryptoObject?.cipher?.let(onSuccess) ?: onFailure(false)
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onFailure(errorCode == BiometricPrompt.ERROR_USER_CANCELED || errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON)
                }
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder().setTitle(title).apply { subtitle?.let(::setSubtitle) }
            .setNegativeButtonText("Use passcode")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .setConfirmationRequired(false).build()
        p.authenticate(info, BiometricPrompt.CryptoObject(cipher))
    }
}
