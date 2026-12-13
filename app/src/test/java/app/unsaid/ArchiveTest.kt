package app.unsaid

import app.unsaid.data.AudioStore
import app.unsaid.data.archive.*
import app.unsaid.security.Crypto
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random

class ArchiveTest {
    private val pw = "correct horse".toCharArray()
    private val iters = ArchiveLimits.MIN_ITERATIONS // test speed; real exports use 600k

    private val aId = AudioStore.newId()
    private val pcm = Random.nextBytes(100_000).let { if (it.size % 2 == 0) it else it.copyOf(it.size - 1) }

    private fun entries() = listOf(
        ManifestEntry(AudioStore.newId(), "TEXT", "Title", "Secret body ✓ ünïcode", 1000, 2000, "SAD", null, null, null),
        ManifestEntry(AudioStore.newId(), "UNSENT_LETTER", null, "Dear you", 1500, 1500, null, null, null, "Mum"),
        ManifestEntry(AudioStore.newId(), "AUDIO", "Voice", null, 3000, 3000, "CALM", aId, 3125, null),
    )

    private val source = object : ArchiveSource {
        override fun entries() = entries
        override fun audioBytes(id: String) = pcm.size.toLong()
        override fun openAudio(id: String): InputStream = ByteArrayInputStream(pcm)
    }
    private val entries = entries()

    private fun export(password: CharArray = pw): ByteArray {
        val bos = ByteArrayOutputStream()
        ArchiveWriter.write(bos, password, iters, 42L, source)
        return bos.toByteArray()
    }

    private class MemSink(val keep: (String) -> Boolean = { true }) : ArchiveSink {
        var manifest: Manifest? = null
        val audio = HashMap<String, ByteArrayOutputStream>()
        override fun onManifest(m: Manifest) { manifest = m }
        override fun wantsAudio(id: String) = keep(id)
        override fun openAudio(id: String): OutputStream = ByteArrayOutputStream().also { audio[id] = it }
        override fun audioComplete(id: String) {}
    }

    private fun kind(block: () -> Unit): ArchiveError {
        try { block() } catch (e: ArchiveException) { return e.kind }
        fail("expected ArchiveException"); throw IllegalStateException()
    }

    @Test fun roundTrip() {
        val sink = MemSink()
        val m = ArchiveReader.read(ByteArrayInputStream(export()), pw, sink)
        assertEquals(3, m.entries.size)
        assertEquals("Secret body ✓ ünïcode", m.entries[0].body)
        assertEquals("Mum", m.entries[1].recipientLabel)
        assertArrayEquals(pcm, sink.audio[aId]!!.toByteArray())
    }

    @Test fun archiveIsEncrypted() {
        val enc = export()
        val s = String(enc, Charsets.ISO_8859_1)
        assertFalse(s.contains("Secret body")); assertFalse(s.contains("manifest.json")); assertFalse(s.contains("PK\u0003\u0004"))
    }

    @Test fun wrongPasswordRejected() {
        assertEquals(ArchiveError.WRONG_PASSWORD_OR_TAMPERED, kind { ArchiveReader.read(ByteArrayInputStream(export()), "nope".toCharArray(), MemSink()) })
    }

    @Test fun tamperedPayloadRejected() {
        val enc = export()
        enc[enc.size / 2] = (enc[enc.size / 2].toInt() xor 0x40).toByte()
        assertEquals(ArchiveError.WRONG_PASSWORD_OR_TAMPERED, kind { ArchiveReader.read(ByteArrayInputStream(enc), pw, MemSink()) })
    }

    @Test fun tamperedHeaderRejected() {
        val enc = export()
        enc[ArchiveFormat.HEADER_BYTES - 1] = (enc[ArchiveFormat.HEADER_BYTES - 1].toInt() xor 1).toByte() // salt byte
        assertEquals(ArchiveError.WRONG_PASSWORD_OR_TAMPERED, kind { ArchiveReader.read(ByteArrayInputStream(enc), pw, MemSink()) })
    }

    @Test fun truncatedRejected() {
        val enc = export()
        for (cut in listOf(enc.size - 1, enc.size - 40, enc.size / 2, ArchiveFormat.HEADER_BYTES + 5)) {
            val k = kind { ArchiveReader.read(ByteArrayInputStream(enc.copyOf(cut)), pw, MemSink()) }
            assertTrue(k == ArchiveError.WRONG_PASSWORD_OR_TAMPERED || k == ArchiveError.MALFORMED)
        }
    }

    @Test fun garbageAndEmptyRejected() {
        assertEquals(ArchiveError.MALFORMED, kind { ArchiveReader.read(ByteArrayInputStream(ByteArray(0)), pw, MemSink()) })
        assertEquals(ArchiveError.MALFORMED, kind { ArchiveReader.read(ByteArrayInputStream(Random.nextBytes(500)), pw, MemSink()) })
    }

    @Test fun futureVersionRejected() {
        val enc = export(); enc[4] = 9
        assertEquals(ArchiveError.UNSUPPORTED_VERSION, kind { ArchiveReader.read(ByteArrayInputStream(enc), pw, MemSink()) })
    }

    @Test fun iterationBoundsEnforced() {
        val enc = export()
        enc[5] = 0x7f // absurd iteration count (DoS guard) - rejected before any KDF work
        assertEquals(ArchiveError.MALFORMED, kind { ArchiveReader.read(ByteArrayInputStream(enc), pw, MemSink()) })
    }

    @Test fun sinkMayDiscardAudio() {
        val sink = MemSink { false }
        ArchiveReader.read(ByteArrayInputStream(export()), pw, sink)
        assertTrue(sink.audio.isEmpty())
    }

    // ---- manifest validation (hand-built archives, as a malicious producer would make) ----
    private fun craft(manifestJson: String, extra: List<Pair<String, ByteArray>> = emptyList()): ByteArray {
        val salt = Crypto.randomBytes(16); val header = ArchiveFormat.header(iters, salt)
        val key = Crypto.pbkdf2(pw, salt, iters)
        val bos = ByteArrayOutputStream(); bos.write(header)
        ZipOutputStream(app.unsaid.security.ChunkedEncryptOutputStream(bos, key, header)).use { z ->
            z.putNextEntry(ZipEntry("manifest.json")); z.write(manifestJson.toByteArray()); z.closeEntry()
            extra.forEach { (n, d) -> z.putNextEntry(ZipEntry(n)); z.write(d); z.closeEntry() }
        }
        return bos.toByteArray()
    }

    private fun json(entry: String, audio: String = "[]", schema: Int = 1, format: Int = 1) =
        """{"format":$format,"schema":$schema,"createdAt":1,"entries":[$entry],"audio":$audio}"""

    private fun textEntry(id: String = AudioStore.newId(), body: String? = "\"hi\"", type: String = "TEXT", mood: String? = null) =
        """{"id":"$id","type":"$type","title":null,"body":$body,"createdAt":1,"updatedAt":1,"mood":${mood?.let { "\"$it\"" }},"audioFileId":null,"audioDurationMs":null,"recipientLabel":null}"""

    @Test fun validManifestAccepted() {
        ArchiveReader.read(ByteArrayInputStream(craft(json(textEntry()))), pw, MemSink())
    }

    @Test fun rejectsBadEntryFields() {
        val bad = listOf(
            json(textEntry(id = "../../etc/passwd")),
            json(textEntry(type = "VIDEO")),
            json(textEntry(body = "null")),
            json(textEntry(mood = "FURIOUS")),
            json(textEntry(id = aId) + "," + textEntry(id = aId)), // duplicate id
            json(textEntry(), schema = 99),
        )
        bad.forEach { j ->
            val k = kind { ArchiveReader.read(ByteArrayInputStream(craft(j)), pw, MemSink()) }
            assertTrue(k == ArchiveError.MALFORMED || k == ArchiveError.UNSUPPORTED_VERSION)
        }
    }

    @Test fun rejectsAudioEntryReferencingUnlistedFile() {
        val e = """{"id":"${AudioStore.newId()}","type":"AUDIO","title":null,"body":null,"createdAt":1,"updatedAt":1,"mood":null,"audioFileId":"${AudioStore.newId()}","audioDurationMs":10,"recipientLabel":null}"""
        assertEquals(ArchiveError.MALFORMED, kind { ArchiveReader.read(ByteArrayInputStream(craft(json(e))), pw, MemSink()) })
    }

    @Test fun rejectsPathTraversalAndUnknownZipEntries() {
        for (name in listOf("../evil", "audio/../../x.pcm", "/abs/path", "audio/not-a-uuid.pcm", "other.txt")) {
            val k = kind { ArchiveReader.read(ByteArrayInputStream(craft(json(textEntry()), listOf(name to ByteArray(2)))), pw, MemSink()) }
            assertEquals(name, ArchiveError.MALFORMED, k)
        }
    }

    @Test fun rejectsAudioSizeMismatch() {
        val id = AudioStore.newId()
        val e = """{"id":"${AudioStore.newId()}","type":"AUDIO","title":null,"body":null,"createdAt":1,"updatedAt":1,"mood":null,"audioFileId":"$id","audioDurationMs":10,"recipientLabel":null}"""
        val j = json(e, """[{"id":"$id","bytes":100}]""")
        assertEquals(ArchiveError.MALFORMED, kind { ArchiveReader.read(ByteArrayInputStream(craft(j, listOf("audio/$id.pcm" to ByteArray(98)))), pw, MemSink()) })
        assertEquals(ArchiveError.MALFORMED, kind { ArchiveReader.read(ByteArrayInputStream(craft(j, listOf("audio/$id.pcm" to ByteArray(102)))), pw, MemSink()) })
        assertEquals(ArchiveError.MALFORMED, kind { ArchiveReader.read(ByteArrayInputStream(craft(j)), pw, MemSink()) }) // listed audio missing
        ArchiveReader.read(ByteArrayInputStream(craft(j, listOf("audio/$id.pcm" to ByteArray(100)))), pw, MemSink())
    }

    @Test fun rejectsOversizedAudioDeclaration() {
        val id = AudioStore.newId()
        val e = """{"id":"${AudioStore.newId()}","type":"AUDIO","title":null,"body":null,"createdAt":1,"updatedAt":1,"mood":null,"audioFileId":"$id","audioDurationMs":10,"recipientLabel":null}"""
        val j = json(e, """[{"id":"$id","bytes":${ArchiveLimits.MAX_AUDIO_FILE_BYTES + 2}}]""")
        assertEquals(ArchiveError.TOO_LARGE, kind { ArchiveReader.read(ByteArrayInputStream(craft(j)), pw, MemSink()) })
    }

    @Test fun rejectsTwoEntriesSharingOneAudioFile() {
        val id = AudioStore.newId()
        fun a() = """{"id":"${AudioStore.newId()}","type":"AUDIO","title":null,"body":null,"createdAt":1,"updatedAt":1,"mood":null,"audioFileId":"$id","audioDurationMs":1,"recipientLabel":null}"""
        assertEquals(ArchiveError.MALFORMED, kind { ArchiveReader.read(ByteArrayInputStream(craft(json(a() + "," + a(), """[{"id":"$id","bytes":2}]"""), listOf("audio/$id.pcm" to ByteArray(2)))), pw, MemSink()) })
    }

    @Test fun manifestEncodeDecodeRoundTrip() {
        val m = Manifest(1, 1, 5, entries, listOf(ManifestAudio(aId, 10)))
        val d = ArchiveFormat.decodeAndValidate(ArchiveFormat.encode(m))
        assertEquals(m, d)
    }
}
