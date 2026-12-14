package com.misbahkhan.grab.media

import java.net.URI

enum class Kind { IMAGE, VIDEO, STREAM, PAGE }

/** Pure URL rules. No Android classes here, so they can be unit tested. */
object MediaUrls {

    private val images = setOf("jpg", "jpeg", "png", "gif", "webp", "avif", "bmp", "heic")
    private val videos = setOf("mp4", "webm", "mkv", "mov", "m4v", "flv", "avi", "3gp")
    private val streams = setOf("m3u8", "mpd")

    fun extension(url: String): String {
        val path = url.substringBefore('#').substringBefore('?')
        val last = path.substringAfterLast('/')
        return if ('.' in last) last.substringAfterLast('.').lowercase() else ""
    }

    fun kindOf(url: String): Kind? {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null
        return when (extension(url)) {
            in images -> Kind.IMAGE
            in videos -> Kind.VIDEO
            in streams -> Kind.STREAM
            else -> null
        }
    }

    /** Address of the original size for sites whose pattern is known, else the same address. */
    fun fullSize(url: String): String {
        val host = try {
            URI(url.substringBefore('?').replace(" ", "%20")).host?.lowercase() ?: return url
        } catch (e: Exception) {
            return url
        }
        return when {
            host == "i.pinimg.com" ->
                url.replace(Regex("/(\\d+x\\d*|\\d+x\\d+_RS)/"), "/originals/")

            host == "pbs.twimg.com" && "/media/" in url -> {
                val base = url.substringBefore('?').substringBeforeLast(":")
                    .let { if (it == "https" || it == "http") url.substringBefore('?') else it }
                val format = Regex("[?&]format=(\\w+)").find(url)?.groupValues?.get(1)
                    ?: extension(base).ifEmpty { "jpg" }
                val plain = if (extension(base).isEmpty()) base else base.substringBeforeLast('.')
                "$plain?format=$format&name=orig"
            }

            host == "upload.wikimedia.org" && "/thumb/" in url ->
                url.substringBefore('?').replace("/thumb/", "/").substringBeforeLast('/')

            host == "preview.redd.it" ->
                "https://i.redd.it/" + url.substringBefore('?').substringAfterLast('/')
                    .substringAfterLast("-v0-")

            host.endsWith("googleusercontent.com") ->
                url.replace(Regex("=([swh]\\d+)(-[\\w-]+)?$"), "=s0")

            else -> url
        }
    }

    /**
     * Largest candidate of an img srcset. An address may itself contain commas, so it
     * ends at white space; only the descriptor after it ends at a comma.
     */
    fun largestInSrcset(srcset: String): String? {
        var best: String? = null
        var bestSize = -1.0
        var i = 0
        while (i < srcset.length) {
            while (i < srcset.length && (srcset[i].isWhitespace() || srcset[i] == ',')) i++
            val start = i
            while (i < srcset.length && !srcset[i].isWhitespace()) i++
            var url = srcset.substring(start, i)
            if (url.isEmpty()) break
            var size = 1.0
            if (url.endsWith(',')) {
                url = url.trimEnd(',')
            } else {
                val from = i
                while (i < srcset.length && srcset[i] != ',') i++
                size = srcset.substring(from, i).trim().dropLast(1).toDoubleOrNull() ?: 1.0
            }
            if (size > bestSize) {
                best = url
                bestSize = size
            }
        }
        return best
    }

    /** Safe file name, without extension. */
    fun baseName(url: String): String {
        val last = url.substringBefore('#').substringBefore('?').trimEnd('/').substringAfterLast('/')
        val name = if ('.' in last) last.substringBeforeLast('.') else last
        return clean(name).ifEmpty { "file" }
    }

    fun clean(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ")
            .trim().trim('.').take(100)

    /** Domain used for cookie files, e.g. www.example.co.uk -> example.co.uk */
    fun baseDomain(host: String): String {
        val parts = host.split('.')
        if (parts.size <= 2) return host
        val shared = parts[parts.size - 2] in setOf("co", "com", "net", "org", "edu", "gov", "ac")
        val keep = if (shared && parts.last().length == 2) 3 else 2
        return parts.takeLast(keep).joinToString(".")
    }
}
