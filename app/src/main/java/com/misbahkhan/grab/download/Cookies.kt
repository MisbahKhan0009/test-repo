package com.misbahkhan.grab.download

import android.webkit.CookieManager
import com.misbahkhan.grab.media.MediaUrls
import java.io.File
import java.net.URI

/** Writes the browser's cookies for some pages in the format yt-dlp reads. */
object Cookies {
    fun writeFile(target: File, urls: List<String>): Boolean {
        val lines = LinkedHashSet<String>()
        for (url in urls) {
            val cookies = CookieManager.getInstance().getCookie(url) ?: continue
            val host = try { URI(url).host } catch (e: Exception) { null } ?: continue
            val domain = "." + MediaUrls.baseDomain(host)
            val secure = if (url.startsWith("https")) "TRUE" else "FALSE"
            for (pair in cookies.split(';')) {
                val name = pair.substringBefore('=').trim()
                if (name.isEmpty() || '=' !in pair) continue
                val value = pair.substringAfter('=').trim()
                lines.add(listOf(domain, "TRUE", "/", secure, "2147483647", name, value).joinToString("\t"))
            }
        }
        if (lines.isEmpty()) return false
        target.writeText("# Netscape HTTP Cookie File\n" + lines.joinToString("\n") + "\n")
        return true
    }
}
