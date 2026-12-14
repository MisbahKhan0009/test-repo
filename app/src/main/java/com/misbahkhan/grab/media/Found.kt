package com.misbahkhan.grab.media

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
) {
    val isSmall: Boolean get() = kind == Kind.IMAGE && width in 1..119 && height in 1..119
}
