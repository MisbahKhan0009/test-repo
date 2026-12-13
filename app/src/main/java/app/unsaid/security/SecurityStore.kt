package app.unsaid.security

import org.json.JSONObject
import java.io.File
import java.util.Base64

/** Biometric-wrapped copy of the master key. Only usable via a Keystore key that requires user authentication. */
data class BiometricBlob(val iv: ByteArray, val blob: ByteArray)

/**
 * SecurityMetadata (SRS 4.5). Contains no plaintext passcode and no plaintext master key.
 * Persisted atomically in app-private storage. Throttle counters live here so force-closing the
 * app does not reset them.
 */
data class SecurityMetadata(
    val formatVersion: Int = 1,
    val kdf: String = "PBKDF2WithHmacSHA256",
    val iterations: Int,
    val salt: ByteArray,
    val wrappedMasterKey: ByteArray,
    val passcodeLength: Int,
    val failedAttempts: Int = 0,
    val lockedUntilEpochMs: Long = 0,
    val biometric: BiometricBlob? = null,
)

interface SecurityStore {
    fun load(): SecurityMetadata?
    fun save(m: SecurityMetadata)
    fun clear()
}

class FileSecurityStore(private val file: File) : SecurityStore {
    private val b64 = Base64.getEncoder()
    private val unb64 = Base64.getDecoder()

    @Synchronized
    override fun load(): SecurityMetadata? {
        if (!file.exists()) return null
        return try {
            val o = JSONObject(file.readText())
            SecurityMetadata(
                formatVersion = o.getInt("v"),
                kdf = o.getString("kdf"),
                iterations = o.getInt("iter"),
                salt = unb64.decode(o.getString("salt")),
                wrappedMasterKey = unb64.decode(o.getString("wmk")),
                passcodeLength = o.getInt("plen"),
                failedAttempts = o.optInt("fails", 0),
                lockedUntilEpochMs = o.optLong("until", 0),
                biometric = o.optJSONObject("bio")?.let {
                    BiometricBlob(unb64.decode(it.getString("iv")), unb64.decode(it.getString("blob")))
                },
            )
        } catch (e: Exception) { null }
    }

    @Synchronized
    override fun save(m: SecurityMetadata) {
        val o = JSONObject()
            .put("v", m.formatVersion).put("kdf", m.kdf).put("iter", m.iterations)
            .put("salt", b64.encodeToString(m.salt)).put("wmk", b64.encodeToString(m.wrappedMasterKey))
            .put("plen", m.passcodeLength).put("fails", m.failedAttempts).put("until", m.lockedUntilEpochMs)
        m.biometric?.let {
            o.put("bio", JSONObject().put("iv", b64.encodeToString(it.iv)).put("blob", b64.encodeToString(it.blob)))
        }
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(o.toString())
        if (!tmp.renameTo(file)) { file.delete(); check(tmp.renameTo(file)) { "rename failed" } }
    }

    @Synchronized
    override fun clear() { file.delete(); File(file.parentFile, file.name + ".tmp").delete() }
}

class InMemorySecurityStore : SecurityStore {
    private var m: SecurityMetadata? = null
    override fun load() = m
    override fun save(m: SecurityMetadata) { this.m = m }
    override fun clear() { m = null }
}
