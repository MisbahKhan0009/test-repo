package app.unsaid.security

import java.security.GeneralSecurityException

sealed interface UnlockResult {
    data class Success(val keys: SessionKeys) : UnlockResult
    /** Wrong passcode. [lockedForMs] > 0 when a lockout now applies. */
    data class Wrong(val lockedForMs: Long) : UnlockResult
    data class Throttled(val remainingMs: Long) : UnlockResult
    /** Key material cannot be recovered (e.g. Keystore key lost). */
    data object Unrecoverable : UnlockResult
}

/**
 * Passcode setup / verification / change, throttling, and the key wrapping hierarchy:
 *
 *   masterKey (random 256-bit)
 *     └─ sealed by K1 = PBKDF2(passcode, salt, iterations)   (AES-256-GCM)
 *          └─ wrapped by Android Keystore key (KeyProtector)  → SecurityMetadata.wrappedMasterKey
 *
 * Wrong passcodes are detected by GCM authentication failure; the passcode is never stored.
 */
class AuthManager(
    private val store: SecurityStore,
    private val protector: KeyProtector,
    private val iterations: Int = DEFAULT_ITERATIONS,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    companion object {
        const val DEFAULT_ITERATIONS = 600_000
        private val AAD = "unsaid/master/v1".toByteArray()
    }

    fun isSetUp(): Boolean = store.load() != null
    fun metadata(): SecurityMetadata? = store.load()
    fun passcodeLength(): Int = store.load()?.passcodeLength ?: PasscodePolicy.DEFAULT_LENGTH

    private fun wrap(master: ByteArray, passcode: CharArray, salt: ByteArray, iter: Int): ByteArray {
        val k1 = Crypto.pbkdf2(passcode, salt, iter)
        try { return protector.wrap(Crypto.seal(k1, master, AAD)) } finally { k1.fill(0) }
    }

    /** Creates a fresh master key and stores it wrapped. Fails if the passcode violates policy. */
    fun setup(passcode: CharArray): SessionKeys {
        require(PasscodePolicy.validate(passcode) == null) { "Passcode rejected by policy" }
        val master = Crypto.randomBytes(Crypto.KEY_BYTES)
        val salt = Crypto.randomBytes(16)
        try {
            store.save(
                SecurityMetadata(
                    iterations = iterations, salt = salt,
                    wrappedMasterKey = wrap(master, passcode, salt, iterations),
                    passcodeLength = passcode.size,
                ),
            )
            return SessionKeys(master)
        } finally { master.fill(0) }
    }

    fun throttleRemainingMs(): Long = store.load()?.let { Throttle.remainingMs(it.lockedUntilEpochMs, clock()) } ?: 0

    private fun unwrapMaster(m: SecurityMetadata, passcode: CharArray): ByteArray {
        val k1 = Crypto.pbkdf2(passcode, m.salt, m.iterations)
        try { return Crypto.open(k1, protector.unwrap(m.wrappedMasterKey), AAD) } finally { k1.fill(0) }
    }

    fun unlock(passcode: CharArray): UnlockResult {
        val m = store.load() ?: return UnlockResult.Unrecoverable
        val remaining = Throttle.remainingMs(m.lockedUntilEpochMs, clock())
        if (remaining > 0) return UnlockResult.Throttled(remaining)
        return try {
            val master = unwrapMaster(m, passcode)
            try {
                store.save(m.copy(failedAttempts = 0, lockedUntilEpochMs = 0))
                UnlockResult.Success(SessionKeys(master))
            } finally { master.fill(0) }
        } catch (e: AuthenticationFailedException) {
            registerFailure(m)
        }
    }

    private fun registerFailure(m: SecurityMetadata): UnlockResult {
        val fails = m.failedAttempts + 1
        val delay = Throttle.delayMsFor(fails)
        store.save(m.copy(failedAttempts = fails, lockedUntilEpochMs = if (delay > 0) clock() + delay else 0))
        return UnlockResult.Wrong(delay)
    }

    /** Re-wraps the same master key under a new passcode; entries and audio need no re-encryption. */
    fun changePasscode(current: CharArray, new: CharArray): UnlockResult {
        require(PasscodePolicy.validate(new) == null) { "Passcode rejected by policy" }
        val m = store.load() ?: return UnlockResult.Unrecoverable
        val remaining = Throttle.remainingMs(m.lockedUntilEpochMs, clock())
        if (remaining > 0) return UnlockResult.Throttled(remaining)
        return try {
            val master = unwrapMaster(m, current)
            try {
                val salt = Crypto.randomBytes(16)
                store.save(
                    m.copy(
                        salt = salt, iterations = iterations,
                        wrappedMasterKey = wrap(master, new, salt, iterations),
                        passcodeLength = new.size, failedAttempts = 0, lockedUntilEpochMs = 0,
                    ),
                )
                UnlockResult.Success(SessionKeys(master))
            } finally { master.fill(0) }
        } catch (e: AuthenticationFailedException) {
            registerFailure(m)
        }
    }

    // ---- Biometric (opt-in). The blob is produced/consumed by platform.BiometricVault. ----

    fun isBiometricEnrolled() = store.load()?.biometric != null

    fun saveBiometric(b: BiometricBlob?) {
        val m = store.load() ?: return
        store.save(m.copy(biometric = b))
    }

    /** Called after the platform layer has authenticated and decrypted the biometric-wrapped master key. */
    fun unlockWithBiometricKey(master: ByteArray): UnlockResult {
        val m = store.load() ?: return UnlockResult.Unrecoverable
        if (m.failedAttempts != 0 || m.lockedUntilEpochMs != 0L) store.save(m.copy(failedAttempts = 0, lockedUntilEpochMs = 0))
        return UnlockResult.Success(SessionKeys(master))
    }

    /**
     * Replaces the master key (used by "Delete all journal data"): after rotation, any residual ciphertext
     * encrypted under the old key is cryptographically inaccessible. Requires the current passcode.
     * Biometric enrolment is dropped and must be re-enabled by the user.
     */
    fun rotateMasterKey(passcode: CharArray): UnlockResult {
        val m = store.load() ?: return UnlockResult.Unrecoverable
        val remaining = Throttle.remainingMs(m.lockedUntilEpochMs, clock())
        if (remaining > 0) return UnlockResult.Throttled(remaining)
        return try {
            unwrapMaster(m, passcode).fill(0)
            val master = Crypto.randomBytes(Crypto.KEY_BYTES)
            try {
                val salt = Crypto.randomBytes(16)
                store.save(
                    m.copy(
                        salt = salt, iterations = iterations, wrappedMasterKey = wrap(master, passcode, salt, iterations),
                        failedAttempts = 0, lockedUntilEpochMs = 0, biometric = null,
                    ),
                )
                UnlockResult.Success(SessionKeys(master))
            } finally { master.fill(0) }
        } catch (e: AuthenticationFailedException) {
            registerFailure(m)
        }
    }

    /** Removes all credentials and the Keystore wrapping key: residual ciphertext becomes unrecoverable. */
    fun destroyCredentials() {
        store.clear()
        try { protector.destroy() } catch (_: GeneralSecurityException) {}
    }
}
