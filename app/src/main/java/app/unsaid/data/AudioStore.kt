package app.unsaid.data

import app.unsaid.security.ChunkedEncryptOutputStream
import app.unsaid.security.ChunkedFileReader
import app.unsaid.security.SessionKeys
import app.unsaid.util.SecureFiles
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * Encrypted audio in app-private storage. Files have opaque UUID names and a per-file key derived from the
 * master key. Audio is encoded as raw PCM and encrypted while being captured, so plaintext audio never
 * touches disk (no temp files).
 */
class AudioStore(private val dir: File, private val keys: SessionKeys) {
    init { dir.mkdirs() }

    companion object {
        private val ID = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
        fun isValidId(id: String) = ID.matches(id)
        fun newId(): String = UUID.randomUUID().toString()
    }

    fun file(id: String): File {
        require(isValidId(id)) { "bad audio id" }
        return File(dir, id)
    }

    fun exists(id: String) = isValidId(id) && file(id).isFile

    fun openWriter(id: String): ChunkedEncryptOutputStream =
        ChunkedEncryptOutputStream(FileOutputStream(file(id)), keys.audioKey(id))

    fun openReader(id: String): ChunkedFileReader = ChunkedFileReader(file(id), keys.audioKey(id))

    fun pcmLength(id: String): Long = openReader(id).use { it.length }

    fun delete(id: String) { if (isValidId(id)) SecureFiles.shred(file(id)) }

    fun allIds(): List<String> = dir.listFiles()?.map { it.name }?.filter(::isValidId) ?: emptyList()

    fun deleteAll() { dir.listFiles()?.forEach { SecureFiles.shred(it) } }
}
