package app.unsaid.security

import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Streaming authenticated encryption used for audio files and export archives.
 *
 * Layout:  "UNSC" | version(1) | noncePrefix(8) | chunk_0 | chunk_1 | ...
 * Each chunk is AES-256-GCM over up to [CHUNK] plaintext bytes. All non-final chunks are exactly
 * [CHUNK] bytes. Nonce = noncePrefix || chunkIndex(4, big endian). AAD = extraAad || index || finalFlag,
 * so chunks cannot be reordered, dropped, or truncated without detection. Memory use is bounded.
 */
object ChunkFormat {
    const val CHUNK = 64 * 1024
    const val VERSION: Byte = 1
    val MAGIC = byteArrayOf('U'.code.toByte(), 'N'.code.toByte(), 'S'.code.toByte(), 'C'.code.toByte())
    const val PREFIX_BYTES = 8
    const val HEADER_BYTES = 4 + 1 + PREFIX_BYTES
    const val ENC_CHUNK = CHUNK + Crypto.TAG_BYTES

    fun cipher(mode: Int, key: ByteArray, prefix: ByteArray, index: Int, final: Boolean, extraAad: ByteArray): Cipher {
        val nonce = ByteBuffer.allocate(Crypto.NONCE_BYTES).put(prefix).putInt(index).array()
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(Crypto.TAG_BITS, nonce))
        c.updateAAD(extraAad)
        c.updateAAD(ByteBuffer.allocate(5).putInt(index).put(if (final) 1 else 0).array())
        return c
    }

    fun readHeader(input: InputStream): ByteArray {
        val h = ByteArray(HEADER_BYTES)
        readFully(input, h, 0, h.size)
        if (!h.copyOfRange(0, 4).contentEquals(MAGIC) || h[4] != VERSION) throw AuthenticationFailedException()
        return h.copyOfRange(5, HEADER_BYTES)
    }

    fun readFully(input: InputStream, b: ByteArray, off: Int, len: Int): Int {
        var n = 0
        while (n < len) {
            val r = input.read(b, off + n, len - n)
            if (r < 0) break
            n += r
        }
        return n
    }
}

class ChunkedEncryptOutputStream(
    private val out: OutputStream,
    private val key: ByteArray,
    private val extraAad: ByteArray = ByteArray(0),
) : OutputStream() {
    private val prefix = Crypto.randomBytes(ChunkFormat.PREFIX_BYTES)
    private val buf = ByteArray(ChunkFormat.CHUNK)
    private var fill = 0
    private var index = 0
    private var closed = false

    init {
        out.write(ChunkFormat.MAGIC); out.write(ChunkFormat.VERSION.toInt()); out.write(prefix)
    }

    override fun write(b: Int) { write(byteArrayOf(b.toByte()), 0, 1) }

    override fun write(b: ByteArray, off: Int, len: Int) {
        check(!closed) { "closed" }
        var o = off; var left = len
        while (left > 0) {
            if (fill == buf.size) flushChunk(false)
            val n = minOf(left, buf.size - fill)
            System.arraycopy(b, o, buf, fill, n)
            fill += n; o += n; left -= n
        }
    }

    private fun flushChunk(final: Boolean) {
        val c = ChunkFormat.cipher(Cipher.ENCRYPT_MODE, key, prefix, index, final, extraAad)
        out.write(c.doFinal(buf, 0, fill))
        index++; fill = 0
    }

    override fun flush() { out.flush() }

    /** Writes the final chunk and closes the underlying stream. Idempotent. */
    override fun close() {
        if (closed) return
        closed = true
        try { flushChunk(true); out.flush() } finally { buf.fill(0); out.close() }
    }
}

class ChunkedDecryptInputStream(
    private val input: InputStream,
    private val key: ByteArray,
    private val extraAad: ByteArray = ByteArray(0),
) : InputStream() {
    private val prefix = ChunkFormat.readHeader(input)
    private var next = ByteArray(ChunkFormat.ENC_CHUNK)
    private var nextLen = ChunkFormat.readFully(input, next, 0, next.size)
    private var cur = ByteArray(0)
    private var pos = 0
    private var index = 0
    private var done = false

    init { if (nextLen == 0) throw AuthenticationFailedException() }

    private fun advance(): Boolean {
        if (done) return false
        val thisLen = nextLen
        val thisBuf = next
        // look ahead to learn whether the chunk we hold is the last one
        next = ByteArray(ChunkFormat.ENC_CHUNK)
        nextLen = if (thisLen < ChunkFormat.ENC_CHUNK) 0 else ChunkFormat.readFully(input, next, 0, next.size)
        val final = nextLen == 0
        if (thisLen < Crypto.TAG_BYTES) throw AuthenticationFailedException()
        try {
            cur = ChunkFormat.cipher(Cipher.DECRYPT_MODE, key, prefix, index, final, extraAad).doFinal(thisBuf, 0, thisLen)
        } catch (e: java.security.GeneralSecurityException) {
            throw AuthenticationFailedException(e)
        }
        thisBuf.fill(0)
        index++; pos = 0
        if (final) done = true
        return true
    }

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        while (pos >= cur.size) { if (!advance()) return -1 }
        val n = minOf(len, cur.size - pos)
        System.arraycopy(cur, pos, b, off, n)
        pos += n
        return n
    }

    override fun close() { cur.fill(0); input.close() }
}

/** Random-access reader (for seeking during playback). Verifies each chunk before returning data. */
class ChunkedFileReader(file: File, private val key: ByteArray) : AutoCloseable {
    private val raf = RandomAccessFile(file, "r")
    private val prefix: ByteArray
    private val chunkCount: Int
    val length: Long
    private var cachedIndex = -1
    private var cached = ByteArray(0)

    init {
        try {
            val fileLen = raf.length()
            val header = ByteArray(ChunkFormat.HEADER_BYTES)
            if (fileLen < header.size + Crypto.TAG_BYTES) throw AuthenticationFailedException()
            raf.readFully(header)
            prefix = ChunkFormat.readHeader(header.inputStream())
            val body = fileLen - ChunkFormat.HEADER_BYTES
            val full = body / ChunkFormat.ENC_CHUNK
            val rem = (body % ChunkFormat.ENC_CHUNK).toInt()
            if (rem in 1 until Crypto.TAG_BYTES) throw AuthenticationFailedException()
            chunkCount = (full + if (rem > 0) 1 else 0).toInt()
            length = full * ChunkFormat.CHUNK + if (rem > 0) rem - Crypto.TAG_BYTES else 0
        } catch (e: Throwable) { raf.close(); throw e }
    }

    private fun load(i: Int) {
        if (i == cachedIndex) return
        val start = ChunkFormat.HEADER_BYTES + i.toLong() * ChunkFormat.ENC_CHUNK
        val len = minOf(ChunkFormat.ENC_CHUNK.toLong(), raf.length() - start).toInt()
        val enc = ByteArray(len)
        raf.seek(start); raf.readFully(enc)
        try {
            cached = ChunkFormat.cipher(Cipher.DECRYPT_MODE, key, prefix, i, i == chunkCount - 1, ByteArray(0)).doFinal(enc)
        } catch (e: java.security.GeneralSecurityException) {
            throw AuthenticationFailedException(e)
        }
        cachedIndex = i
    }

    /** Reads up to [len] bytes at [position]; returns -1 at end of data. */
    fun read(position: Long, dst: ByteArray, off: Int, len: Int): Int {
        if (position >= length) return -1
        var done = 0
        var p = position
        while (done < len && p < length) {
            load((p / ChunkFormat.CHUNK).toInt())
            val inChunk = (p % ChunkFormat.CHUNK).toInt()
            val n = minOf(len - done, cached.size - inChunk)
            if (n <= 0) throw IOException("corrupt chunk")
            System.arraycopy(cached, inChunk, dst, off + done, n)
            done += n; p += n
        }
        return done
    }

    override fun close() { cached.fill(0); raf.close() }
}

@Suppress("unused")
private fun eof(): Nothing = throw EOFException()
