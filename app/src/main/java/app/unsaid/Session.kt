package app.unsaid

import android.content.Context
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import app.unsaid.data.AudioStore
import app.unsaid.data.JournalRepository
import app.unsaid.data.archive.ArchiveService
import app.unsaid.data.db.UnsaidDatabase
import app.unsaid.security.SessionKeys
import java.io.File

/**
 * Everything that exists only while the app is unlocked: derived keys, the open encrypted database,
 * the audio store, and the ViewModels that hold decrypted content. [close] tears all of it down.
 */
class UnlockedSession(private val context: Context, val keys: SessionKeys) : ViewModelStoreOwner, AutoCloseable {
    private val store = ViewModelStore()
    override val viewModelStore: ViewModelStore get() = store

    private val dbKey = keys.databaseKey()
    private val opened = UnsaidDatabase.open(context, dbKey)
    val db: UnsaidDatabase = opened.first
    private val passphrase = opened.second
    val audio = AudioStore(File(context.filesDir, "audio"), keys)
    val journal = JournalRepository(db.dao(), audio)
    val archive = ArchiveService(context, db, journal, audio)
    val id: Long = keys.id

    /** One-line, non-sensitive confirmation (e.g. "Entry deleted.") shown briefly by the nav host. */
    val notice = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    init { dbKey.fill(0) }

    override fun close() {
        store.clear() // cancels every ViewModel (stops recording/playback, drops decrypted state) first
        runCatching { db.close() }
        passphrase.fill(0)
        keys.close()
    }
}
