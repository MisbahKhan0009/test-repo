package com.misbahkhan.grab.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.webkit.CookieManager
import android.widget.ImageView
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** Small image loader for the picker grid. */
object Thumbs {
    private val pool = Executors.newFixedThreadPool(4)
    private val main = Handler(Looper.getMainLooper())
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun load(view: ImageView, url: String?, referer: String, userAgent: String) {
        view.tag = url
        view.setImageBitmap(url?.let { cache.get(it) })
        if (url == null || cache.get(url) != null) return
        pool.execute {
            if (view.tag != url) return@execute
            val bitmap = try { fetch(url, referer, userAgent) } catch (e: Exception) { null }
            if (bitmap != null) {
                cache.put(url, bitmap)
                main.post { if (view.tag == url) view.setImageBitmap(bitmap) }
            }
        }
    }

    private fun fetch(url: String, referer: String, userAgent: String): Bitmap? {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 15_000
        connection.setRequestProperty("Referer", referer)
        connection.setRequestProperty("User-Agent", userAgent)
        CookieManager.getInstance().getCookie(url)?.let { connection.setRequestProperty("Cookie", it) }
        val bytes = connection.inputStream.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(32 * 1024)
            while (out.size() < 8 * 1024 * 1024) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
            }
            out.toByteArray()
        }
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        var sample = 1
        while (options.outWidth / sample > 400 || options.outHeight / sample > 400) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}
