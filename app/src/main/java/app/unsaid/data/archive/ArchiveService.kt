package app.unsaid.data.archive

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.room.withTransaction
import app.unsaid.data.AudioStore
import app.unsaid.data.JournalRepository
import app.unsaid.data.SCHEMA_VERSION
import app.unsaid.data.db.EntryEntity
import app.unsaid.data.db.UnsaidDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream

enum class ImportMode { MERGE, REPLACE }
data class ImportResult(val imported: Int, val skippedDuplicates: Int, val audioFiles: Int)

class PcmInputStream(private val reader: app.unsaid.security.ChunkedFileReader) : InputStream() {
    private var pos = 0L
    override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xff }
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val n = reader.read(pos, b, off, len); if (n > 0) pos += n; return n
    }
    override fun close() = reader.close()
}

/** User-initiated export/import through Storage Access Framework URIs only. */
class ArchiveService(
    private val context: Context,
    private val db: UnsaidDatabase,
    private val journal: JournalRepository,
    private val audio: AudioStore,
    private val iterations: Int = 600_000,
) {
    suspend fun export(uri: Uri, password: CharArray, onProgress: (Float) -> Unit = {}) = withContext(Dispatchers.IO) {
        val all = db.dao().all()
        val source = object : ArchiveSource {
            override fun entries() = all.map {
                ManifestEntry(it.id, it.type, it.title, it.body, it.createdAt, it.updatedAt, it.mood, it.audioFileId, it.audioDurationMs, it.recipientLabel)
            }
            override fun audioBytes(id: String) = audio.pcmLength(id)
            override fun openAudio(id: String): InputStream = PcmInputStream(audio.openReader(id))
        }
        try {
            val out = context.contentResolver.openOutputStream(uri, "w") ?: error("cannot open destination")
            out.buffered().use { ArchiveWriter.write(it, password, iterations, System.currentTimeMillis(), source, onProgress) }
        } catch (t: Throwable) {
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) } // don't leave a partial archive
            throw t
        }
    }

    suspend fun import(uri: Uri, password: CharArray, mode: ImportMode): ImportResult = withContext(Dispatchers.IO) {
        val existing = journal.existingIds()
        val oldAudio = audio.allIds()
        val written = HashMap<String, String>() // archive audio id -> new local id
        var manifest: Manifest? = null
        var importable = emptySet<String>()
        val sink = object : ArchiveSink {
            override fun onManifest(m: Manifest) {
                manifest = m
                importable = m.entries.filter { mode == ImportMode.REPLACE || it.id !in existing }
                    .mapNotNull { it.audioFileId }.toSet()
            }
            override fun wantsAudio(id: String) = id in importable
            override fun openAudio(id: String): OutputStream {
                val newId = AudioStore.newId(); written[id] = newId
                return audio.openWriter(newId)
            }
            override fun audioComplete(id: String) {}
        }
        try {
            val ins = context.contentResolver.openInputStream(uri) ?: error("cannot open source")
            ins.buffered().use { ArchiveReader.read(it, password, sink) }
            val m = manifest!!
            val toInsert = m.entries.filter { mode == ImportMode.REPLACE || it.id !in existing }
            val entities = toInsert.map {
                EntryEntity(
                    it.id, it.type, it.title, it.body, it.createdAt, it.updatedAt, it.mood,
                    it.audioFileId?.let { a -> written[a] ?: error("missing audio") }, it.audioDurationMs, it.recipientLabel, SCHEMA_VERSION,
                )
            }
            // One transaction: a failure leaves existing data untouched.
            db.withTransaction {
                if (mode == ImportMode.REPLACE) { db.dao().deleteAllEntries(); db.dao().deleteAllDrafts() }
                entities.forEach { db.dao().upsert(it) }
            }
            if (mode == ImportMode.REPLACE) oldAudio.forEach { audio.delete(it) }
            ImportResult(entities.size, m.entries.size - entities.size, written.size)
        } catch (t: Throwable) {
            written.values.forEach { audio.delete(it) }
            throw t
        }
    }
}
