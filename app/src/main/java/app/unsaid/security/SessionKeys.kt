package app.unsaid.security

/**
 * In-memory unlocked session. Holds the master key only while the app is unlocked; sub-keys are
 * derived on demand with HKDF so that each purpose uses an independent key.
 * JVM memory cannot be zeroized with certainty; [close] clears our copy best-effort.
 */
class SessionKeys(master: ByteArray) : AutoCloseable {
    private var master: ByteArray? = master.copyOf()
    val id: Long = System.nanoTime()

    val isOpen get() = master != null

    private fun m() = master ?: throw IllegalStateException("Session locked")

    fun databaseKey(): ByteArray = Crypto.hkdf(m(), "unsaid/db/v1")
    fun audioKey(fileId: String): ByteArray = Crypto.hkdf(m(), "unsaid/audio/v1/$fileId")
    internal fun masterCopy(): ByteArray = m().copyOf()

    override fun close() { master?.fill(0); master = null }
}
