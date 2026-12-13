package app.unsaid

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.unsaid.data.AudioStore
import app.unsaid.data.EntryFilter
import app.unsaid.data.EntryType
import app.unsaid.data.JournalRepository
import app.unsaid.data.Mood
import app.unsaid.data.db.UnsaidDatabase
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
class StorageInstrumentedTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dbName = "test-${System.nanoTime()}.db"
    private lateinit var keys: SessionKeys
    private lateinit var audio: AudioStore
    private lateinit var db: UnsaidDatabase
    private lateinit var repo: JournalRepository
    private lateinit var audioDir: File

    @Before fun setUp() {
        keys = SessionKeys(Crypto.randomBytes(32))
        audioDir = File(ctx.cacheDir, "audio-test-${System.nanoTime()}")
        audio = AudioStore(audioDir, keys)
        db = UnsaidDatabase.open(ctx, keys.databaseKey(), dbName).first
        repo = JournalRepository(db.dao(), audio)
    }

    @After fun tearDown() {
        db.close(); UnsaidDatabase.deleteFiles(ctx, dbName); audioDir.deleteRecursively(); keys.close()
    }

    @Test fun textEntryRoundTripAndIsEncryptedAtRest() = runBlocking {
        val e = repo.saveText("new:TEXT", EntryType.TEXT, "A title", "UNIQUE-PLAINTEXT-MARKER-12345", Mood.SAD, null)
        assertEquals("UNIQUE-PLAINTEXT-MARKER-12345", repo.get(e.id)!!.body)
        db.close()
        val raw = ctx.getDatabasePath(dbName).readBytes()
        assertFalse("plaintext must not appear on disk", String(raw, Charsets.ISO_8859_1).contains("UNIQUE-PLAINTEXT-MARKER"))
        assertFalse("not a plain SQLite file", String(raw.copyOf(16), Charsets.ISO_8859_1).startsWith("SQLite format 3"))
    }

    @Test fun wrongKeyCannotOpenDatabase() = runBlocking {
        repo.saveText("new:TEXT", EntryType.TEXT, null, "secret body", null, null)
        db.close()
        val bad = UnsaidDatabase.open(ctx, Crypto.randomBytes(32), dbName).first
        try {
            assertThrows(Exception::class.java) { runBlocking { bad.dao().allIds() } }
        } finally { runCatching { bad.close() } }
        // re-open for tearDown with the right key
        db = UnsaidDatabase.open(ctx, keys.databaseKey(), dbName).first
    }

    @Test fun updateDeleteSearchAndFilters() = runBlocking {
        val a = repo.saveText("new:TEXT", EntryType.TEXT, "Morning", "I felt hollow today", Mood.NUMB, null)
        val b = repo.saveText("new:UNSENT_LETTER", EntryType.UNSENT_LETTER, null, "Dear Sam, I miss you", Mood.LONELY, "Sam")
        assertEquals(2, repo.observe(EntryFilter()).first().size)
        assertEquals(listOf(a.id), repo.observe(EntryFilter(query = "hollow")).first().map { it.id })
        assertEquals(listOf(b.id), repo.observe(EntryFilter(query = "sam")).first().map { it.id })
        assertEquals(listOf(a.id), repo.observe(EntryFilter(query = "morn")).first().map { it.id })
        assertEquals(listOf(b.id), repo.observe(EntryFilter(type = EntryType.UNSENT_LETTER)).first().map { it.id })
        assertEquals(listOf(a.id), repo.observe(EntryFilter(mood = Mood.NUMB)).first().map { it.id })
        assertEquals(listOf(a.id), repo.observe(EntryFilter(query = "numb")).first().map { it.id }) // by mood label
        assertTrue(repo.observe(EntryFilter(query = "100%")).first().isEmpty()) // LIKE wildcard is escaped
        assertTrue(repo.observe(EntryFilter(fromMs = Long.MAX_VALUE - 1)).first().isEmpty())

        repo.updateText(a.id, "Morning", "Edited body", null, null)
        assertEquals("Edited body", repo.get(a.id)!!.body)
        assertNull(repo.get(a.id)!!.mood)
        assertTrue(repo.get(a.id)!!.updatedAt >= a.updatedAt)

        repo.delete(a.id)
        assertNull(repo.get(a.id))
        assertTrue(repo.observe(EntryFilter(query = "hollow")).first().isEmpty())
    }

    @Test fun draftsPersistAndClearOnSave() = runBlocking {
        repo.saveDraft("new:TEXT", EntryType.TEXT, "t", "half a thought", null, "", null)
        assertEquals("half a thought", repo.draft("new:TEXT")!!.body)
        repo.saveText("new:TEXT", EntryType.TEXT, "t", "whole thought", null, null)
        assertNull(repo.draft("new:TEXT"))
        repo.saveDraft("new:TEXT", EntryType.TEXT, "", "", null, "", null) // empty draft removes itself
        assertNull(repo.draft("new:TEXT"))
    }

    @Test fun audioIsEncryptedOpaqueAndDeletedWithEntry() = runBlocking {
        val id = AudioStore.newId()
        val pcm = ByteArray(200_000) { (it % 251).toByte() }
        audio.openWriter(id).use { it.write(pcm) }
        val f = audio.file(id)
        assertTrue(f.exists()); assertTrue(AudioStore.isValidId(f.name)) // opaque UUID name
        assertFalse(f.readBytes().copyOfRange(20, 60).contentEquals(pcm.copyOfRange(0, 40)))
        audio.openReader(id).use { r ->
            val buf = ByteArray(1000); assertEquals(1000, r.read(70_000, buf, 0, 1000))
            assertArrayEquals(pcm.copyOfRange(70_000, 71_000), buf)
        }
        val e = repo.saveAudio(id, 6250, "v", null)
        repo.saveDraft("edit:${e.id}", EntryType.TEXT, "x", "y", null, "", e.id)
        repo.delete(e.id)
        assertFalse("audio file removed with entry", f.exists())
        assertNull(repo.draft("edit:${e.id}"))
    }

    @Test fun orphanedAudioIsSwept() = runBlocking {
        val kept = AudioStore.newId(); val orphan = AudioStore.newId()
        audio.openWriter(kept).use { it.write(ByteArray(10)) }
        audio.openWriter(orphan).use { it.write(ByteArray(10)) }
        repo.saveAudio(kept, 1, null, null)
        assertEquals(1, repo.sweepOrphanAudio())
        assertTrue(audio.exists(kept)); assertFalse(audio.exists(orphan))
    }

    @Test fun deleteAllRemovesEverything() = runBlocking {
        repo.saveText("new:TEXT", EntryType.TEXT, null, "one", null, null)
        val id = AudioStore.newId(); audio.openWriter(id).use { it.write(ByteArray(10)) }; repo.saveAudio(id, 1, null, null)
        repo.saveDraft("new:TEXT", EntryType.TEXT, "", "draft", null, "", null)
        repo.deleteAll()
        assertEquals(0, repo.observe(EntryFilter()).first().size)
        assertTrue(audio.allIds().isEmpty()); assertNull(repo.draft("new:TEXT"))
    }

    @Test fun audioPathTraversalRejected() {
        assertThrows(IllegalArgumentException::class.java) { audio.file("../../etc/passwd") }
    }
}
