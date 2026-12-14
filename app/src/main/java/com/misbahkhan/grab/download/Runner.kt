package com.misbahkhan.grab.download

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import android.os.Process
import android.util.Log
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import com.misbahkhan.grab.App
import com.misbahkhan.grab.media.MediaUrls
import com.misbahkhan.grab.media.Videos
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Downloads one task into a private folder, then moves the result to Download/Grab. */
class Runner(private val context: Context, private val task: Task, private val onProgress: () -> Unit) {

    private val attempt = task.attempt
    private val active get() = task.status == Status.RUNNING && task.attempt == attempt

    fun run() {
        val dir = staging(context, task).apply { mkdirs() }
        if (task.engine) engine(dir) else direct(dir)
        if (!active) return
        publish(dir)
    }

    private var sampleTime = 0L
    private var sampleBytes = 0L

    /** Turns a byte count into percent and speed, twice a second. */
    private fun measure(received: Long, total: Long) {
        val now = System.currentTimeMillis()
        if (sampleTime == 0L) {
            sampleTime = now
            sampleBytes = received
        } else if (now - sampleTime >= 500) {
            task.speed = (received - sampleBytes).coerceAtLeast(0) * 1000 / (now - sampleTime)
            sampleTime = now
            sampleBytes = received
            if (total > 0) task.progress = (received * 100 / total).toInt()
            onProgress()
        }
    }

    private fun engine(dir: File) {
        App.awaitEngine()
        val parts = Settings.parts(context)
        if (parts == 1) {
            ytdlp(dir, 1, aria = false)
            return
        }
        try {
            ytdlp(dir, parts, aria = true)
        } catch (e: YoutubeDLException) {
            // Some servers refuse several connections, so try once more the plain way.
            if (!active) return
            Log.e("Grab", "aria2c failed, trying without it: ${e.message?.take(300)}")
            File(dir, "out").deleteRecursively()
            ytdlp(dir, parts, aria = false)
        }
    }

    private fun ytdlp(dir: File, parts: Int, aria: Boolean) {
        val out = File(dir, "out").apply { mkdirs() }
        val request = YoutubeDLRequest(task.url)
            .addOption("-o", out.absolutePath + "/%(title).100B [%(id).40B].%(ext)s")
            .addOption("-f", "bv*+ba/b")
            .addOption("--merge-output-format", "mp4/mkv")
            .addOption("--no-playlist")
            .addOption("--no-mtime")
            .addOption("--concurrent-fragments", parts)
            .addOption("--user-agent", task.userAgent)
            .addOption("--referer", task.referer)
        // Prefers the largest quality up to the wanted one, else the smallest above it.
        val sort = if (task.quality > 0) "res:${task.quality},ext:mp4:m4a" else "res,ext:mp4:m4a"
        request.addOption("-S", sort)
        if (aria) {
            request.addOption("--downloader", "libaria2c.so")
            request.addOption("--downloader", "dash,m3u8:native")
            val certificates = File(
                context.noBackupFilesDir, "youtubedl-android/packages/python/usr/etc/tls/cert.pem"
            )
            // Added last so these win over the library's own aria2c arguments.
            request.addCommands(
                listOf(
                    "--downloader-args",
                    "aria2c:-x$parts -s$parts -j$parts -k1M --summary-interval=1 " +
                        "--ca-certificate=${certificates.absolutePath}",
                )
            )
        }
        val cookies = File(dir, "cookies.txt")
        if (Cookies.writeFile(cookies, listOf(task.url, task.referer))) {
            request.addOption("--cookies", cookies.absolutePath)
        }
        var last = 0L
        YoutubeDL.getInstance().execute(request, task.id) { percent, _, line ->
            val speed = Videos.speedIn(line)
            if (speed != null) task.speed = speed
            val now = System.currentTimeMillis()
            if (now - last > 500) {
                last = now
                if (percent >= 0) task.progress = percent.toInt()
                onProgress()
            }
        }
    }

    private fun direct(dir: File) {
        try {
            fetch(dir, task.url)
        } catch (e: HttpError) {
            val other = task.fallback ?: throw e
            File(dir, "part").delete()
            fetch(dir, other)
        }
    }

    private class HttpError(val code: Int) : IOException("Server answered $code")

    private fun connect(url: String, range: String?): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 20_000
        connection.readTimeout = 30_000
        connection.setRequestProperty("User-Agent", task.userAgent)
        connection.setRequestProperty("Referer", task.referer)
        // Ranges count bytes of the file itself, so no compression on the way.
        connection.setRequestProperty("Accept-Encoding", "identity")
        CookieManager.getInstance().getCookie(url)?.let { connection.setRequestProperty("Cookie", it) }
        range?.let { connection.setRequestProperty("Range", it) }
        return connection
    }

    private fun fetch(dir: File, start: String) {
        val part = File(dir, "part")
        val parts = Settings.parts(context)
        val state = File(part.path + ".segments")
        var url = start
        // A half finished single stream stays single; otherwise ask whether ranges work.
        var probe = parts > 1 && (part.length() == 0L || state.exists())
        for (hop in 0 until 10) {
            val range = when {
                probe -> "bytes=0-0"
                part.length() > 0 -> "bytes=${part.length()}-"
                else -> null
            }
            val connection = connect(url, range)
            try {
                val code = connection.responseCode
                if (code in 300..399) {
                    url = URL(URL(url), connection.getHeaderField("Location") ?: throw HttpError(code)).toString()
                    continue
                }
                if (code == 416) {
                    part.delete()
                    probe = false
                    continue
                }
                if (code != 200 && code != 206) throw HttpError(code)
                val type = connection.contentType?.substringBefore(';')?.trim()?.lowercase() ?: ""
                if (type == "text/html") throw HttpError(code)
                if (probe) {
                    probe = false
                    val total = connection.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: 0L
                    if (code != 206 || total < SPLIT_FROM) {
                        state.delete()
                        part.delete()
                        continue
                    }
                    Segments(part, total, parts) { from, to -> connect(url, "bytes=$from-$to") }
                        .run({ active }) { measure(it, total) }
                } else {
                    state.delete()
                    save(connection, part, resume = code == 206)
                }
                if (!active) return
                finish(dir, part, start, url, type)
                return
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Too many redirects")
    }

    private fun finish(dir: File, part: File, start: String, url: String, type: String) {
        val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(type)
            ?: MediaUrls.extension(url).ifEmpty { "bin" }
        val out = File(dir, "out").apply { mkdirs() }
        if (!part.renameTo(File(out, MediaUrls.baseName(start) + "." + extension))) {
            throw IOException("Could not save the file")
        }
    }

    private fun save(connection: HttpURLConnection, part: File, resume: Boolean) {
        var done = if (resume) part.length() else 0L
        val total = connection.contentLength.toLong().let { if (it > 0) it + done else -1L }
        connection.inputStream.use { input ->
            FileOutputStream(part, resume).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (active) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    output.write(buffer, 0, n)
                    done += n
                    measure(done, total)
                }
            }
        }
        if (active && total > 0 && done < total) throw IOException("Connection dropped")
    }

    private fun publish(dir: File) {
        val results = File(dir, "out").listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
            ?.sortedByDescending { it.length() }
        if (results.isNullOrEmpty()) throw IOException("Nothing was downloaded")
        val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Grab")
        if (!folder.exists() && !folder.mkdirs()) throw IOException("Cannot create Download/Grab")
        val saved = results.map { source ->
            val target = free(folder, source.name)
            if (!source.renameTo(target)) {
                source.copyTo(target)
                source.delete()
            }
            target.absolutePath
        }
        task.file = saved.first()
        MediaScannerConnection.scanFile(context, saved.toTypedArray(), null, null)
        dir.deleteRecursively()
    }

    private fun free(folder: File, name: String): File {
        var file = File(folder, name)
        var n = 2
        while (file.exists()) {
            val dot = name.lastIndexOf('.')
            val numbered = if (dot > 0) "${name.substring(0, dot)} ($n)${name.substring(dot)}" else "$name ($n)"
            file = File(folder, numbered)
            n++
        }
        return file
    }

    companion object {
        /** Smaller files come down in one piece. */
        private const val SPLIT_FROM = 1024 * 1024L

        /** Stops aria2c or ffmpeg left behind by a stopped task; they are not children the library kills. */
        fun killHelpers(task: Task) {
            val me = Process.myPid()
            File("/proc").listFiles()?.forEach { entry ->
                val pid = entry.name.toIntOrNull() ?: return@forEach
                if (pid == me) return@forEach
                val command = try { File(entry, "cmdline").readText() } catch (e: Exception) { return@forEach }
                if ("staging/${task.id}" in command) Process.killProcess(pid)
            }
        }

        fun staging(context: Context, task: Task) =
            File(context.getExternalFilesDir(null) ?: context.filesDir, "staging/${task.id}")
    }
}
