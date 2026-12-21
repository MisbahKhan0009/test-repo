package com.misbahkhan.grab.media

/** Rules that make several files of one video show up as a single entry. */
object Videos {

    /** Heights offered in the app. 0 means the best there is. */
    const val AUTO = -1
    val qualities = listOf(AUTO, 360, 480, 720, 1080, 0)

    fun name(quality: Int) = when (quality) {
        AUTO -> "Auto"
        0 -> "Best"
        else -> "${quality}p"
    }

    private val size = Regex("(?<![0-9])(\\d{3,4})x(\\d{3,4})(?![0-9])")
    private val height = Regex("(?i)(?<![a-z0-9])(2160|1440|1080|720|576|540|480|360|270|240|144)p?(?![a-z0-9])")

    /** Height named in an address or a label, 0 if none. */
    fun heightIn(text: String): Int {
        val path = text.substringBefore('?')
        size.find(path)?.let { m ->
            return minOf(m.groupValues[1].toInt(), m.groupValues[2].toInt())
        }
        return height.findAll(path).lastOrNull()?.groupValues?.get(1)?.toInt() ?: 0
    }

    /** The same for every quality of one file. */
    fun family(url: String): String {
        if (heightIn(url) == 0) return url
        return height.replace(size.replace(url.substringBefore('?').substringBefore('#'), "#"), "#")
    }

    /** The wanted height, else the next one below, else the smallest above. [AUTO] and 0 are special. */
    fun <T> pick(options: List<T>, wanted: Int, heightOf: (T) -> Int): T {
        val known = options.filter { heightOf(it) > 0 }
        if (known.isEmpty()) return options.first()
        if (wanted == 0) return known.maxByOrNull(heightOf)!!
        // Auto is the best up to 1080p, and 720p when everything on offer is bigger.
        if (wanted == AUTO) {
            return known.filter { heightOf(it) <= 1080 }.maxByOrNull(heightOf) ?: return pick(options, 720, heightOf)
        }
        return known.filter { heightOf(it) <= wanted }.maxByOrNull(heightOf)
            ?: known.minByOrNull(heightOf)!!
    }

    /** Addresses a master playlist points to: its qualities and its separate audio tracks. */
    fun playlistParts(base: String, text: String): List<String> {
        if ("#EXT-X-STREAM-INF" !in text) return emptyList()
        val found = ArrayList<String>()
        val lines = text.lines().map { it.trim() }
        lines.forEachIndexed { i, line ->
            val uri = when {
                line.startsWith("#EXT-X-STREAM-INF") -> lines.drop(i + 1).firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                line.startsWith("#EXT-X-MEDIA") || line.startsWith("#EXT-X-I-FRAME") ->
                    Regex("URI=\"([^\"]+)\"").find(line)?.groupValues?.get(1)
                else -> null
            } ?: return@forEachIndexed
            try {
                found.add(java.net.URI(base).resolve(uri).toString())
            } catch (e: Exception) {
                // A line that is not an address is ignored.
            }
        }
        return found
    }

    /** Bytes a second from a progress line of yt-dlp or aria2c, or null. */
    fun speedIn(line: String): Long? {
        val match = Regex("(?:\\bat\\s+|\\bDL:\\s*)([\\d.]+)\\s*([KMG])?i?B").find(line) ?: return null
        val number = match.groupValues[1].toDoubleOrNull() ?: return null
        val scale = when (match.groupValues[2]) {
            "K" -> 1L shl 10
            "M" -> 1L shl 20
            "G" -> 1L shl 30
            else -> 1L
        }
        return (number * scale).toLong()
    }

    fun speedText(bytes: Long): String = when {
        bytes >= 1 shl 20 -> String.format(java.util.Locale.US, "%.1f MB/s", bytes / 1048576.0)
        bytes >= 1024 -> "${bytes / 1024} KB/s"
        else -> "$bytes B/s"
    }
}
