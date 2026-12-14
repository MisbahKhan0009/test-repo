package com.misbahkhan.grab.download

import android.content.Context

/** What the Settings sheet changes. */
object Settings {
    const val DEFAULT_AT_ONCE = 3
    const val DEFAULT_PARTS = 4
    const val MAX_AT_ONCE = 6
    const val MAX_PARTS = 16

    private fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun atOnce(context: Context) = prefs(context).getInt("atOnce", DEFAULT_AT_ONCE)
    fun parts(context: Context) = prefs(context).getInt("parts", DEFAULT_PARTS)
    fun quality(context: Context) = prefs(context).getInt("quality", 720)

    fun setAtOnce(context: Context, value: Int) {
        val n = value.coerceIn(1, MAX_AT_ONCE)
        prefs(context).edit().putInt("atOnce", n).apply()
        Downloads.setAtOnce(n)
    }

    fun setParts(context: Context, value: Int) =
        prefs(context).edit().putInt("parts", value.coerceIn(1, MAX_PARTS)).apply()

    fun setQuality(context: Context, value: Int) = prefs(context).edit().putInt("quality", value).apply()
}
