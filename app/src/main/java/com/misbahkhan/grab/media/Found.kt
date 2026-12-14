package com.misbahkhan.grab.media

/** One quality of a video. [height] is 0 when unknown. */
data class Variant(val url: String, val height: Int)

/** One thing the user can tick in the picker. */
data class Found(
    val url: String,
    val kind: Kind,
    val title: String,
    val thumb: String? = null,
    /** Used if [url] (an upgraded full size address) fails. */
    val fallback: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    /** Other qualities of the same video, [url] among them. */
    val variants: List<Variant> = emptyList(),
    /** Seen in the page's player or on the network, so yt-dlp's entry replaces it. */
    val player: Boolean = false,
) {
    val isSmall: Boolean get() = kind == Kind.IMAGE && width in 1..119 && height in 1..119

    /** The address to download for a wanted quality. */
    fun urlFor(quality: Int): String =
        if (variants.size < 2) url else Videos.pick(variants, quality) { it.height }.url
}
