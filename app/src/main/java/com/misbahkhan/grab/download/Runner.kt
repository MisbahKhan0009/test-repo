package com.misbahkhan.grab.download

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import com.misbahkhan.grab.App
import com.misbahkhan.grab.media.MediaUrls
import com.yausername.youtubedl_android.YoutubeDL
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

    private fun engine(dir: File) {
        App.awaitEngine()
        val out = File(dir, "out").apply { mkdirs() }
        val request = YoutubeDLRequest(task.url)
            .addOption("-o", out.absolutePath + "/%(title).100B [%(id).40B].%(ext)s")
            .addOption("-f", "bv*+ba/b")
            .addOption("--merge-output-format", "mp4/mkv")
            .addOption("--no-playlist")
            .addOption("--no-mtime")
            .addOption("--user-agent", task.userAgent)
            .addOption("--referer", task.referer)
        val cookies = File(dir, "cookies.txt")
        if (Cookies.writeFile(cookies, listOf(task.url, task.referer))) {
            request.addOption("--cookies", cookies.absolutePath)
        }
        var last = 0L
        YoutubeDL.getInstance().execute(request, task.id) { percent, _, _ ->
            val now = System.currentTimeMillis()
            if (percent >= 0 && now - last > 500) {
                last = now
                task.progress = percent.toInt()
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

    private fun fetch(dir: File, start: String) {
        val part = File(dir, "part")
        var url = start
        for (hop in 0 until 8) {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 20_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", task.userAgent)
            connection.setRequestProperty("Referer", task.referer)
            CookieManager.getInstance().getCookie(url)?.let { connection.setRequestProperty("Cookie", it) }
            if (part.length() > 0) connection.setRequestProperty("Range", "bytes=${part.length()}-")
            try {
                val code = connection.responseCode
                if (code in 300..399) {
                    url = URL(URL(url), connection.getHeaderField("Location") ?: throw HttpError(code)).toString()
                    continue
                }
                if (code == 416) {
                    part.delete()
                    continue
                }
                if (code != 200 && code != 206) throw HttpError(code)
                val type = connection.contentType?.substringBefore(';')?.trim()?.lowercase() ?: ""
                if (type == "text/html") throw HttpError(code)
                save(connection, part, resume = code == 206)
                if (!active) return
                val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(type)
                    ?: MediaUrls.extension(url).ifEmpty { "bin" }
                val out = File(dir, "out").apply { mkdirs() }
                if (!part.renameTo(File(out, MediaUrls.baseName(start) + "." + extension))) {
                    throw IOException("Could not save the file")
                }
                return
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Too many redirects")
    }

    private fun save(connection: HttpURLConnection, part: File, resume: Boolean) {
        var done = if (resume) part.length() else 0L
        val total = connection.contentLength.toLong().let { if (it > 0) it + done else -1L }
        var last = 0L
        connection.inputStream.use { input ->
            FileOutputStream(part, resume).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (active) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    output.write(buffer, 0, n)
                    done += n
                    val now = System.currentTimeMillis()
                    if (total > 0 && now - last > 500) {
                        last = now
                        task.progress = (done * 100 / total).toInt()
                        onProgress()
                    }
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
        fun staging(context: Context, task: Task) =
            File(context.getExternalFilesDir(null) ?: context.filesDir, "staging/${task.id}")
    }
}
