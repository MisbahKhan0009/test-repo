package app.unsaid

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.unsaid.data.AudioStore
import app.unsaid.data.EntryFilter
import app.unsaid.data.EntryType
import app.unsaid.data.Mood
import app.unsaid.data.archive.ArchiveError
import app.unsaid.data.archive.ArchiveException
import app.unsaid.data.archive.ImportMode
import app.unsaid.security.Crypto
import app.unsaid.security.SessionKeys
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ArchiveInstrumentedTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var session: UnlockedSession
    private val out = File(ctx.cacheDir, "export-${System.nanoTime()}.unsaid")
    private val pw = "an archive password".toCharArray()

    @Before fun setUp() {
        File(ctx.filesDir, "audio").deleteRecursively()
        ctx.getDatabasePath("unsaid.db").delete()
        session = UnlockedSession(ctx, SessionKeys(Crypto.randomBytes(32)))
    }
    @After fun tearDown() { session.close(); out.delete() }

    private fun seed() = runBlocking {
        session.journal.saveText("new:TEXT", EntryType.TEXT, "T", "my private text", Mood.CALM, null)
        val id = AudioStore.newId()
        session.audio.openWriter(id).use { it.write(ByteArray(64_000) { b -> (b % 100).toByte() }) }
        session.journal.saveAudio(id, 2000, "voice", Mood.SAD)
    }

    @Test fun exportThenMergeImportIsIdempotentAndEncrypted() = runBlocking {
        seed()
        session.archive.export(Uri.fromFile(out), pw)
        assertTrue(out.length() > 0)
        assertFalse(String(out.readBytes(), Charsets.ISO_8859_1).contains("my private text"))
        val r = session.archive.import(Uri.fromFile(out), pw, ImportMode.MERGE)
        assertEquals(0, r.imported); assertEquals(2, r.skippedDuplicates)
        assertEquals(2, session.journal.observe(EntryFilter()).first().size)
        assertEquals(1, session.audio.allIds().size) // no duplicate audio copies
    }

    @Test fun replaceImportRestoresContentAfterWipe() = runBlocking {
        seed()
        session.archive.export(Uri.fromFile(out), pw)
        session.journal.deleteAll()
        assertEquals(0, session.journal.observe(EntryFilter()).first().size)
        val r = session.archive.import(Uri.fromFile(out), pw, ImportMode.REPLACE)
        assertEquals(2, r.imported)
        val items = session.journal.observe(EntryFilter()).first()
        assertEquals(2, items.size)
        val audio = items.first { it.type == "AUDIO" }
        val full = session.journal.get(audio.id)!!
        session.audio.openReader(full.audioFileId!!).use { assertEquals(64_000L, it.length) }
    }

    @Test fun wrongPasswordAndTamperedArchivesAreRejectedWithoutChangingData() = runBlocking {
        seed()
        session.archive.export(Uri.fromFile(out), pw)
        val before = session.journal.observe(EntryFilter()).first().map { it.id }.toSet()
        val e1 = runCatching { session.archive.import(Uri.fromFile(out), "wrong".toCharArray(), ImportMode.REPLACE) }.exceptionOrNull()
        assertEquals(ArchiveError.WRONG_PASSWORD_OR_TAMPERED, (e1 as ArchiveException).kind)
        val bytes = out.readBytes(); bytes[bytes.size / 2] = (bytes[bytes.size / 2].toInt() xor 1).toByte(); out.writeBytes(bytes)
        val e2 = runCatching { session.archive.import(Uri.fromFile(out), pw, ImportMode.REPLACE) }.exceptionOrNull()
        assertTrue(e2 is ArchiveException)
        assertEquals(before, session.journal.observe(EntryFilter()).first().map { it.id }.toSet())
        assertEquals(1, session.audio.allIds().size)
    }
}
