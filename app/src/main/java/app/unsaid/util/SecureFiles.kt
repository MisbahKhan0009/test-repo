package app.unsaid.util

import java.io.File
import java.io.RandomAccessFile
import java.security.SecureRandom

object SecureFiles {
    /**
     * Best-effort secure delete: overwrite then unlink. Flash storage wear-levelling means an app cannot
     * guarantee physical erasure; the real protection is that the content is encrypted and its key is destroyed.
     */
    fun shred(file: File) {
        try {
            if (file.isFile && file.length() > 0) {
                RandomAccessFile(file, "rw").use { raf ->
                    val rnd = SecureRandom(); val buf = ByteArray(64 * 1024)
                    var left = raf.length()
                    raf.seek(0)
                    while (left > 0) {
                        rnd.nextBytes(buf)
                        val n = minOf(left, buf.size.toLong()).toInt()
                        raf.write(buf, 0, n); left -= n
                    }
                    raf.fd.sync()
                }
            }
        } catch (_: Exception) { /* fall through to delete */ }
        file.delete()
    }
}
