package com.misbahkhan.grab.ui

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import com.misbahkhan.grab.AdBlock
import com.misbahkhan.grab.R

/** What a new tab shows: a search field, common sites, bookmarks and the ad block switch. */
class StartPage(
    context: Context,
    private val onSearch: () -> Unit,
    private val onOpen: (String) -> Unit,
    private val onAdBlock: (Boolean) -> Unit,
) : ScrollView(context) {

    private class Site(val name: String, val url: String, val colour: String)

    private val sites = listOf(
        Site("YouTube", "https://m.youtube.com/", "#FF6B5E"),
        Site("Instagram", "https://www.instagram.com/", "#F48FC0"),
        Site("Pinterest", "https://www.pinterest.com/", "#F6A5A5"),
        Site("Facebook", "https://m.facebook.com/", "#8DB8FF"),
        Site("Reddit", "https://www.reddit.com/", "#FFA25E"),
        Site("X", "https://x.com/", "#E8E2DC"),
        Site("Vimeo", "https://vimeo.com/", "#7ED7E0"),
        Site("Google", "https://www.google.com/", "#A9D98C"),
    )

    private val column = Style.column(context)

    init {
        background = GrainBackground()
        isFillViewport = true
        val side = Style.dp(context, 20)
        column.setPadding(side, Style.dp(context, 40), side, Style.dp(context, 24))
        addView(column)
    }

    fun show(bookmarks: List<Pair<String, String>>) {
        column.removeAllViews()
        column.addView(Style.label(context, "Grab", 56f, Style.text, "Bold"))

        val search = Style.row(context).apply {
            background = Style.box(context, Style.surfaceHigh, 30)
            setPadding(Style.dp(context, 20), 0, Style.dp(context, 20), 0)
            contentDescription = "Search Google"
            addView(Style.icon(context, R.drawable.i_search, Style.accent))
            val hint = Style.label(context, "Search Google or type an address", 16f, Style.dim)
            hint.isSingleLine = true
            addView(hint, Style.weighted())
            Style.gap(hint, left = 12)
        }
        Style.pressable(search, onSearch)
        column.addView(search, Style.fill(Style.dp(context, 60)))
        Style.gap(search, top = 24)

        sites.chunked(4).forEach { four ->
            val line = Style.row(context)
            four.forEach { line.addView(tile(it), Style.weighted()) }
            column.addView(line, Style.fill())
            Style.gap(line, top = 22)
        }

        val ads = Style.row(context)
        ads.background = Style.box(context, Style.surface, 22)
        val pad = Style.dp(context, 18)
        ads.setPadding(pad, pad, pad, pad)
        val words = Style.column(context)
        words.addView(Style.label(context, "Ad block", 17f, Style.text, "SemiBold"))
        val state = Style.label(context, "", 14f, Style.dim)
        words.addView(state, Style.fill())
        Style.gap(state, top = 4)
        ads.addView(words, Style.weighted())
        val toggle = Toggle(context, AdBlock.enabled)
        ads.addView(toggle)
        fun describe() {
            state.text = if (AdBlock.enabled) "On for every site" else "Off"
        }
        describe()
        ads.contentDescription = "Ad block switch"
        Style.pressable(ads) {
            toggle.on = !toggle.on
            onAdBlock(toggle.on)
            describe()
        }
        column.addView(ads, Style.fill())
        Style.gap(ads, top = 28)

        if (bookmarks.isNotEmpty()) {
            val title = Style.label(context, "Bookmarks", 20f, Style.text, "SemiBold")
            column.addView(title, Style.fill())
            Style.gap(title, top = 30, bottom = 4)
            bookmarks.takeLast(8).reversed().forEach { (name, url) ->
                val item = Style.row(context)
                item.minimumHeight = Style.dp(context, 52)
                item.addView(Style.icon(context, R.drawable.i_bookmark, Style.accent, 18))
                val words2 = Style.label(context, name, 15f)
                words2.isSingleLine = true
                item.addView(words2, Style.weighted())
                Style.gap(words2, left = 14)
                Style.pressable(item) { onOpen(url) }
                column.addView(item, Style.fill())
            }
        }
    }

    private fun tile(site: Site) = Style.column(context).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        contentDescription = site.name
        val letter = Style.label(context, site.name.take(1), 24f, Color.parseColor("#140F0D"), "Bold")
        letter.gravity = Gravity.CENTER
        letter.background = Style.box(context, Color.parseColor(site.colour), 22)
        addView(letter, LinearLayout.LayoutParams(Style.dp(context, 62), Style.dp(context, 62)))
        val name = Style.label(context, site.name, 13f, Style.dim)
        name.isSingleLine = true
        name.gravity = Gravity.CENTER
        addView(name, Style.fill())
        Style.gap(name, top = 8)
        Style.pressable(this) { onOpen(site.url) }
    }
}
