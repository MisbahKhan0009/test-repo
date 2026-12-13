package app.unsaid

import app.unsaid.security.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.random.Random

class CryptoTest {
    private val key = Crypto.randomBytes(32)

    @Test fun sealOpenRoundTrip() {
        val pt = "private thought".toByteArray()
        assertArrayEquals(pt, Crypto.open(key, Crypto.seal(key, pt, byteArrayOf(1)), byteArrayOf(1)))
    }

    @Test fun nonceIsUniquePerSeal() {
        val a = Crypto.seal(key, ByteArray(8)); val b = Crypto.seal(key, ByteArray(8))
        assertFalse(a.contentEquals(b))
    }

    @Test fun wrongKeyFails() {
        val blob = Crypto.seal(key, ByteArray(10))
        assertThrows(AuthenticationFailedException::class.java) { Crypto.open(Crypto.randomBytes(32), blob) }
    }

    @Test fun tamperedCiphertextFails() {
        val blob = Crypto.seal(key, "hello world".toByteArray())
        blob[blob.size - 3] = (blob[blob.size - 3].toInt() xor 1).toByte()
        assertThrows(AuthenticationFailedException::class.java) { Crypto.open(key, blob) }
    }

    @Test fun wrongAadFails() {
        val blob = Crypto.seal(key, ByteArray(4), byteArrayOf(1))
        assertThrows(AuthenticationFailedException::class.java) { Crypto.open(key, blob, byteArrayOf(2)) }
    }

    @Test fun hkdfDomainSeparation() {
        assertFalse(Crypto.hkdf(key, "a").contentEquals(Crypto.hkdf(key, "b")))
        assertArrayEquals(Crypto.hkdf(key, "a"), Crypto.hkdf(key, "a"))
    }

    @Test fun pbkdf2DependsOnSaltAndSecret() {
        val s1 = Crypto.randomBytes(16); val s2 = Crypto.randomBytes(16)
        assertArrayEquals(Crypto.pbkdf2("123".toCharArray(), s1, 1000), Crypto.pbkdf2("123".toCharArray(), s1, 1000))
        assertFalse(Crypto.pbkdf2("123".toCharArray(), s1, 1000).contentEquals(Crypto.pbkdf2("123".toCharArray(), s2, 1000)))
        assertFalse(Crypto.pbkdf2("123".toCharArray(), s1, 1000).contentEquals(Crypto.pbkdf2("124".toCharArray(), s1, 1000)))
    }

    // ---- chunked stream cipher ----
    private fun encrypt(data: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray {
        val bos = ByteArrayOutputStream()
        ChunkedEncryptOutputStream(bos, key, aad).use { it.write(data) }
        return bos.toByteArray()
    }

    private fun decrypt(enc: ByteArray, aad: ByteArray = ByteArray(0)) =
        ChunkedDecryptInputStream(ByteArrayInputStream(enc), key, aad).use { it.readBytes() }

    @Test fun chunkedRoundTripVariousSizes() {
        for (n in listOf(0, 1, 100, ChunkFormat.CHUNK - 1, ChunkFormat.CHUNK, ChunkFormat.CHUNK + 1, 3 * ChunkFormat.CHUNK, 3 * ChunkFormat.CHUNK + 17)) {
            val d = Random.nextBytes(n)
            assertArrayEquals("size $n", d, decrypt(encrypt(d)))
        }
    }

    @Test fun chunkedCiphertextHidesPlaintext() {
        val d = ByteArray(1000) { 'A'.code.toByte() }
        val enc = encrypt(d)
        assertFalse(String(enc, Charsets.ISO_8859_1).contains("AAAAAAAAAA"))
    }

    @Test fun chunkedDetectsTamper() {
        val enc = encrypt(Random.nextBytes(ChunkFormat.CHUNK * 2 + 5))
        enc[ChunkFormat.HEADER_BYTES + 10] = (enc[ChunkFormat.HEADER_BYTES + 10].toInt() xor 1).toByte()
        assertThrows(AuthenticationFailedException::class.java) { decrypt(enc) }
    }

    @Test fun chunkedDetectsTruncationAtChunkBoundary() {
        val enc = encrypt(Random.nextBytes(ChunkFormat.CHUNK * 3 + 5))
        val cut = enc.copyOf(ChunkFormat.HEADER_BYTES + 2 * ChunkFormat.ENC_CHUNK)
        assertThrows(AuthenticationFailedException::class.java) { decrypt(cut) }
    }

    @Test fun chunkedDetectsWrongAad() {
        val enc = encrypt(Random.nextBytes(500), byteArrayOf(9))
        assertThrows(AuthenticationFailedException::class.java) { decrypt(enc, byteArrayOf(8)) }
    }

    @Test fun randomAccessReaderMatchesStream() {
        val d = Random.nextBytes(ChunkFormat.CHUNK * 2 + 1234)
        val f = File.createTempFile("unsaid", ".bin")
        try {
            f.writeBytes(encrypt(d))
            ChunkedFileReader(f, key).use { r ->
                assertEquals(d.size.toLong(), r.length)
                val buf = ByteArray(5000)
                for (pos in listOf(0L, 10L, ChunkFormat.CHUNK - 100L, ChunkFormat.CHUNK * 2L + 1000)) {
                    val n = r.read(pos, buf, 0, buf.size)
                    assertArrayEquals(d.copyOfRange(pos.toInt(), pos.toInt() + n), buf.copyOf(n))
                }
                assertEquals(-1, r.read(d.size.toLong(), buf, 0, 10))
            }
        } finally { f.delete() }
    }

    @Test fun randomAccessReaderRejectsWrongKeyAndTruncation() {
        val d = Random.nextBytes(ChunkFormat.CHUNK * 2 + 10)
        val f = File.createTempFile("unsaid", ".bin")
        try {
            val enc = encrypt(d)
            f.writeBytes(enc)
            ChunkedFileReader(f, Crypto.randomBytes(32)).use {
                assertThrows(AuthenticationFailedException::class.java) { it.read(0, ByteArray(10), 0, 10) }
            }
            f.writeBytes(enc.copyOf(ChunkFormat.HEADER_BYTES + ChunkFormat.ENC_CHUNK))
            ChunkedFileReader(f, key).use {
                assertThrows(AuthenticationFailedException::class.java) { it.read(0, ByteArray(10), 0, 10) }
            }
        } finally { f.delete() }
    }
}
