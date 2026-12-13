package app.unsaid.data.archive

import app.unsaid.data.AudioStore
import app.unsaid.data.EntryType
import app.unsaid.data.Mood
import app.unsaid.security.AuthenticationFailedException
import app.unsaid.security.ChunkedDecryptInputStream
import app.unsaid.security.ChunkedEncryptOutputStream
import app.unsaid.security.Crypto
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Encrypted archive ("*.unsaid").
 *
 *   "UNSA" | version(1) | pbkdf2Iterations(4) | salt(16) | ChunkedCipher stream(AAD = the 25 header bytes)
 *   └ ZIP:  manifest.json (first), audio/<uuid>.pcm ...
 *
 * The archive key is derived from a user-chosen archive password; the internal master/database keys are
 * never exported. Whole-stream authenticated encryption detects tampering, reordering and truncation.
 */
data class ManifestEntry(
    val id: String, val type: String, val title: String?, val body: String?, val createdAt: Long, val updatedAt: Long,
    val mood: String?, val audioFileId: String?, val audioDurationMs: Long?, val recipientLabel: String?,
)

data class ManifestAudio(val id: String, val bytes: Long)

data class Manifest(
    val formatVersion: Int, val schemaVersion: Int, val createdAt: Long,
    val entries: List<ManifestEntry>, val audio: List<ManifestAudio>,
)

enum class ArchiveError { WRONG_PASSWORD_OR_TAMPERED, UNSUPPORTED_VERSION, MALFORMED, TOO_LARGE }

class ArchiveException(val kind: ArchiveError, cause: Throwable? = null) : Exception(kind.name, cause)

object ArchiveLimits {
    const val MAX_MANIFEST_BYTES = 64L * 1024 * 1024
    const val MAX_ENTRIES = 200_000
    const val MAX_AUDIO_FILE_BYTES = 4L * 1024 * 1024 * 1024
    const val MAX_TOTAL_AUDIO_BYTES = 32L * 1024 * 1024 * 1024
    const val MAX_TITLE = 2_000
    const val MAX_BODY = 10_000_000
    const val MAX_RECIPIENT = 1_000
    const val MIN_ITERATIONS = 100_000
    const val MAX_ITERATIONS = 5_000_000
}

object ArchiveFormat {
    const val FORMAT_VERSION = 1
    const val SCHEMA_VERSION = 1
    const val HEADER_BYTES = 4 + 1 + 4 + 16
    val MAGIC = byteArrayOf('U'.code.toByte(), 'N'.code.toByte(), 'S'.code.toByte(), 'A'.code.toByte())
    const val MANIFEST = "manifest.json"
    private val AUDIO_NAME = Regex("^audio/([0-9a-f-]{36})\\.pcm$")

    fun audioName(id: String) = "audio/$id.pcm"
    fun audioIdFromName(name: String): String? = AUDIO_NAME.matchEntire(name)?.groupValues?.get(1)?.takeIf(AudioStore::isValidId)

    fun header(iterations: Int, salt: ByteArray): ByteArray =
        ByteBuffer.allocate(HEADER_BYTES).put(MAGIC).put(FORMAT_VERSION.toByte()).putInt(iterations).put(salt).array()

    fun encode(m: Manifest): ByteArray {
        val o = JSONObject().put("format", m.formatVersion).put("schema", m.schemaVersion).put("createdAt", m.createdAt)
        val arr = JSONArray()
        for (e in m.entries) arr.put(
            JSONObject().put("id", e.id).put("type", e.type).put("title", e.title ?: JSONObject.NULL)
                .put("body", e.body ?: JSONObject.NULL).put("createdAt", e.createdAt).put("updatedAt", e.updatedAt)
                .put("mood", e.mood ?: JSONObject.NULL).put("audioFileId", e.audioFileId ?: JSONObject.NULL)
                .put("audioDurationMs", e.audioDurationMs ?: JSONObject.NULL)
                .put("recipientLabel", e.recipientLabel ?: JSONObject.NULL),
        )
        o.put("entries", arr)
        o.put("audio", JSONArray().also { a -> m.audio.forEach { a.put(JSONObject().put("id", it.id).put("bytes", it.bytes)) } })
        return o.toString().toByteArray(Charsets.UTF_8)
    }

    private fun JSONObject.str(k: String, max: Int): String? =
        if (isNull(k)) null else getString(k).also { if (it.length > max) throw ArchiveException(ArchiveError.TOO_LARGE) }

    /** Parses and fully validates a manifest. Throws [ArchiveException] on anything unexpected. */
    fun decodeAndValidate(bytes: ByteArray): Manifest {
        try {
            val o = JSONObject(String(bytes, Charsets.UTF_8))
            val format = o.getInt("format"); val schema = o.getInt("schema")
            if (format != FORMAT_VERSION || schema < 1 || schema > SCHEMA_VERSION) throw ArchiveException(ArchiveError.UNSUPPORTED_VERSION)
            val ea = o.getJSONArray("entries"); val aa = o.getJSONArray("audio")
            if (ea.length() > ArchiveLimits.MAX_ENTRIES || aa.length() > ArchiveLimits.MAX_ENTRIES) throw ArchiveException(ArchiveError.TOO_LARGE)
            val audio = (0 until aa.length()).map { i ->
                val a = aa.getJSONObject(i)
                ManifestAudio(a.getString("id"), a.getLong("bytes"))
            }
            var total = 0L
            val audioIds = HashSet<String>()
            for (a in audio) {
                if (!AudioStore.isValidId(a.id) || !audioIds.add(a.id)) throw ArchiveException(ArchiveError.MALFORMED)
                if (a.bytes < 0 || a.bytes > ArchiveLimits.MAX_AUDIO_FILE_BYTES || a.bytes % 2L != 0L) throw ArchiveException(ArchiveError.TOO_LARGE)
                total += a.bytes
                if (total > ArchiveLimits.MAX_TOTAL_AUDIO_BYTES) throw ArchiveException(ArchiveError.TOO_LARGE)
            }
            val ids = HashSet<String>()
            val usedAudio = HashSet<String>()
            val entries = (0 until ea.length()).map { i ->
                val e = ea.getJSONObject(i)
                val me = ManifestEntry(
                    id = e.getString("id"), type = e.getString("type"),
                    title = e.str("title", ArchiveLimits.MAX_TITLE), body = e.str("body", ArchiveLimits.MAX_BODY),
                    createdAt = e.getLong("createdAt"), updatedAt = e.getLong("updatedAt"),
                    mood = e.str("mood", 64), audioFileId = e.str("audioFileId", 64),
                    audioDurationMs = if (e.isNull("audioDurationMs")) null else e.getLong("audioDurationMs"),
                    recipientLabel = e.str("recipientLabel", ArchiveLimits.MAX_RECIPIENT),
                )
                validateEntry(me, audioIds); if (!ids.add(me.id)) throw ArchiveException(ArchiveError.MALFORMED)
                if (me.audioFileId != null && !usedAudio.add(me.audioFileId)) throw ArchiveException(ArchiveError.MALFORMED)
                me
            }
            return Manifest(format, schema, o.getLong("createdAt"), entries, audio)
        } catch (e: JSONException) { throw ArchiveException(ArchiveError.MALFORMED, e) }
    }

    private fun validateEntry(e: ManifestEntry, audioIds: Set<String>) {
        fun bad(): Nothing = throw ArchiveException(ArchiveError.MALFORMED)
        if (!AudioStore.isValidId(e.id)) bad()
        val type = runCatching { EntryType.valueOf(e.type) }.getOrNull() ?: bad()
        if (e.mood != null && Mood.fromName(e.mood) == null) bad()
        if (e.createdAt < 0 || e.updatedAt < 0) bad()
        when (type) {
            EntryType.AUDIO -> {
                if (e.audioFileId == null || e.audioFileId !in audioIds || e.audioDurationMs == null || e.audioDurationMs < 0) bad()
            }
            else -> if (e.body.isNullOrBlank() || e.audioFileId != null) bad()
        }
    }
}

/** What the exporter needs from storage. */
interface ArchiveSource {
    fun entries(): List<ManifestEntry>
    fun audioBytes(id: String): Long
    fun openAudio(id: String): InputStream
}

/** Where the importer puts data. All decisions (dedupe, replace) are the sink's. */
interface ArchiveSink {
    /** Called once with the validated manifest. Return false for audio ids whose data should be discarded. */
    fun onManifest(m: Manifest)
    fun wantsAudio(id: String): Boolean
    fun openAudio(id: String): OutputStream
    fun audioComplete(id: String)
}

object ArchiveWriter {
    fun write(
        out: OutputStream, password: CharArray, iterations: Int, createdAt: Long, source: ArchiveSource,
        onProgress: (Float) -> Unit = {},
    ) {
        val entries = source.entries()
        val audioIds = entries.mapNotNull { it.audioFileId }.distinct()
        val audio = audioIds.map { ManifestAudio(it, source.audioBytes(it)) }
        val salt = Crypto.randomBytes(16)
        val header = ArchiveFormat.header(iterations, salt)
        val key = Crypto.pbkdf2(password, salt, iterations)
        try {
            out.write(header)
            val zip = ZipOutputStream(ChunkedEncryptOutputStream(out, key, header))
            zip.setLevel(6)
            zip.putNextEntry(ZipEntry(ArchiveFormat.MANIFEST))
            zip.write(ArchiveFormat.encode(Manifest(ArchiveFormat.FORMAT_VERSION, ArchiveFormat.SCHEMA_VERSION, createdAt, entries, audio)))
            zip.closeEntry()
            audio.forEachIndexed { i, a ->
                zip.putNextEntry(ZipEntry(ArchiveFormat.audioName(a.id)))
                var copied = 0L
                source.openAudio(a.id).use { ins ->
                    val buf = ByteArray(32 * 1024)
                    while (true) { val n = ins.read(buf); if (n < 0) break; zip.write(buf, 0, n); copied += n }
                }
                check(copied == a.bytes) { "audio length changed during export" }
                zip.closeEntry()
                onProgress((i + 1f) / audio.size)
            }
            zip.close()
        } finally { key.fill(0) }
    }
}

object ArchiveReader {
    fun read(input: InputStream, password: CharArray, sink: ArchiveSink): Manifest {
        val header = ByteArray(ArchiveFormat.HEADER_BYTES)
        try {
            var n = 0
            while (n < header.size) { val r = input.read(header, n, header.size - n); if (r < 0) break; n += r }
            if (n < header.size || !header.copyOfRange(0, 4).contentEquals(ArchiveFormat.MAGIC)) throw ArchiveException(ArchiveError.MALFORMED)
            if (header[4].toInt() != ArchiveFormat.FORMAT_VERSION) throw ArchiveException(ArchiveError.UNSUPPORTED_VERSION)
            val bb = ByteBuffer.wrap(header, 5, 20)
            val iterations = bb.int
            if (iterations !in ArchiveLimits.MIN_ITERATIONS..ArchiveLimits.MAX_ITERATIONS) throw ArchiveException(ArchiveError.MALFORMED)
            val salt = ByteArray(16).also { bb.get(it) }
            val key = Crypto.pbkdf2(password, salt, iterations)
            try { return readBody(ChunkedDecryptInputStream(input, key, header), sink) } finally { key.fill(0) }
        } catch (e: AuthenticationFailedException) {
            throw ArchiveException(ArchiveError.WRONG_PASSWORD_OR_TAMPERED, e)
        } catch (e: ArchiveException) { throw e
        } catch (e: ZipException) { throw ArchiveException(ArchiveError.MALFORMED, e)
        } catch (e: java.io.IOException) {
            val c = generateSequence<Throwable>(e) { it.cause }.firstOrNull { it is AuthenticationFailedException }
            throw ArchiveException(if (c != null) ArchiveError.WRONG_PASSWORD_OR_TAMPERED else ArchiveError.MALFORMED, e)
        }
    }

    private fun readBody(dec: InputStream, sink: ArchiveSink): Manifest {
        val zip = ZipInputStream(dec)
        val first = zip.nextEntry ?: throw ArchiveException(ArchiveError.MALFORMED)
        if (first.name != ArchiveFormat.MANIFEST) throw ArchiveException(ArchiveError.MALFORMED)
        val manifest = ArchiveFormat.decodeAndValidate(readCapped(zip, ArchiveLimits.MAX_MANIFEST_BYTES))
        sink.onManifest(manifest)
        val expected = manifest.audio.associate { it.id to it.bytes }
        val seen = HashSet<String>()
        while (true) {
            val e = zip.nextEntry ?: break
            val id = ArchiveFormat.audioIdFromName(e.name) ?: throw ArchiveException(ArchiveError.MALFORMED)
            val size = expected[id] ?: throw ArchiveException(ArchiveError.MALFORMED)
            if (!seen.add(id)) throw ArchiveException(ArchiveError.MALFORMED)
            val keep = sink.wantsAudio(id)
            var count = 0L
            val buf = ByteArray(32 * 1024)
            val out = if (keep) sink.openAudio(id) else null
            try {
                while (true) {
                    val n = zip.read(buf); if (n < 0) break
                    count += n
                    if (count > size) throw ArchiveException(ArchiveError.MALFORMED)
                    out?.write(buf, 0, n)
                }
            } finally { out?.close() }
            if (count != size) throw ArchiveException(ArchiveError.MALFORMED)
            if (keep) sink.audioComplete(id)
        }
        if (seen.size != expected.size) throw ArchiveException(ArchiveError.MALFORMED)
        // Drain so that the final authenticated chunk is verified (detects truncation/trailing tampering).
        val drain = ByteArray(8192)
        while (dec.read(drain) >= 0) { /* discard */ }
        return manifest
    }

    private fun readCapped(ins: InputStream, max: Long): ByteArray {
        val bos = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val n = ins.read(buf); if (n < 0) break
            total += n
            if (total > max) throw ArchiveException(ArchiveError.TOO_LARGE)
            bos.write(buf, 0, n)
        }
        return bos.toByteArray()
    }
}
