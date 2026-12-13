package app.unsaid.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed (where available) outer wrapping layer. The master key is first wrapped with a
 * passcode-derived key, and that blob is then wrapped again by a non-exportable Android Keystore key.
 * An offline attacker who copies app storage therefore also needs the device's Keystore, which
 * defeats offline brute-force of the (small) PIN space.
 */
interface KeyProtector {
    fun wrap(data: ByteArray): ByteArray
    /** @throws AuthenticationFailedException if the blob cannot be unwrapped (e.g. Keystore key gone). */
    fun unwrap(blob: ByteArray): ByteArray
    fun destroy()
}

class AndroidKeystoreProtector(private val alias: String = "unsaid_wrap_v1") : KeyProtector {
    private fun key(create: Boolean): SecretKey? {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        if (!create) return null
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return gen.generateKey()
    }

    override fun wrap(data: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(true))
        return c.iv + c.doFinal(data)
    }

    override fun unwrap(blob: ByteArray): ByteArray {
        val k = key(false) ?: throw AuthenticationFailedException()
        if (blob.size < Crypto.NONCE_BYTES + Crypto.TAG_BYTES) throw AuthenticationFailedException()
        try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(Crypto.TAG_BITS, blob.copyOfRange(0, Crypto.NONCE_BYTES)))
            return c.doFinal(blob, Crypto.NONCE_BYTES, blob.size - Crypto.NONCE_BYTES)
        } catch (e: java.security.GeneralSecurityException) {
            throw AuthenticationFailedException(e)
        }
    }

    override fun destroy() {
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias) }
    }
}

/** Software protector for JVM unit tests only. */
class SoftwareKeyProtector(private val key: ByteArray = Crypto.randomBytes(Crypto.KEY_BYTES)) : KeyProtector {
    override fun wrap(data: ByteArray) = Crypto.seal(key, data, "ks".toByteArray())
    override fun unwrap(blob: ByteArray) = Crypto.open(key, blob, "ks".toByteArray())
    override fun destroy() { key.fill(0) }
}
