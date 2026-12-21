package com.misbahkhan.grab.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.misbahkhan.grab.R
import com.misbahkhan.grab.media.Found
import com.misbahkhan.grab.media.Kind
import com.misbahkhan.grab.media.Videos

/** Full screen list of what was found, with single, multiple and select all. */
class Picker(
    context: Context,
    private val referer: String,
    private val userAgent: String,
    initialQuality: Int,
    private val onDownload: (List<Found>, Int) -> Unit,
    /** Pages to follow after this one (0 for none), the quality, and the videos found here. */
    private val onAll: (Int, Int, List<Found>) -> Unit,
    private val onScroll: () -> Unit,
    private val onClose: () -> Unit,
) : LinearLayout(context) {

    private enum class Filter(val label: String) { ALL("All"), VIDEOS("Videos"), IMAGES("Images") }

    // Every property the screen reads while drawing is declared above init.
    private val items = LinkedHashMap<String, Found>()
    private val selected = LinkedHashSet<String>()
    private val covered = HashSet<String>()
    private var engineFound = false
    private var quality = initialQuality
    private var choosing = false
    private var pages = 0
    private var shown = emptyList<Found>()
    private var filter = Filter.ALL
    private var showSmall = false

    var note = ""
        set(value) {
            field = value
            refresh()
        }

    private val title = Style.label(context, "", 28f, Style.text, "Bold")
    private val status = Style.label(context, "", 14f, Style.dim)
    private val filterChips = Filter.values().map { f ->
        Style.pill(context, f.label) { filter = f; refresh() }
    }
    private val smallChip = Style.pill(context, "Icons off") { showSmall = !showSmall; refresh() }
    private val selectButton = Style.pill(context, "Select all") { toggleAll() }
    private val downloadButton = Style.pill(context, "Download", R.drawable.i_download, Style.surfaceHigh, Style.text) {
        val chosen = items.values.filter { it.url in selected }
        if (chosen.isNotEmpty()) onDownload(chosen, quality)
    }
    private val qualityChip = Style.pill(context, "720p", R.drawable.i_film) { choosing = !choosing; refresh() }
    private val choices = Style.row(context)
    private val choiceChips = Videos.qualities.map { q ->
        Style.pill(context, Videos.name(q)) { quality = q; choosing = false; refresh() }
    }
    private val pagesChip = Style.pill(context, "Off") {
        val steps = listOf(0, 2, 3, 5, 10)
        pages = steps[(steps.indexOf(pages) + 1) % steps.size]
        refresh()
    }
    private val allButton = Style.pill(context, "All videos", R.drawable.i_download, Style.accent, Style.onAccent) {
        val videos = videos()
        if (videos.isNotEmpty()) onAll(pages, quality, videos)
    }
    private val empty = Style.label(context, "Nothing found yet", 16f, Style.dim)
    private val adapter = Cells()

    init {
        orientation = VERTICAL
        background = GrainBackground()
        isClickable = true
        val pad = Style.dp(context, 14)
        setPadding(pad, pad, pad, pad)

        val top = Style.row(context)
        val words = Style.column(context)
        words.addView(title)
        words.addView(status, Style.fill())
        Style.gap(status, top = 6)
        top.addView(words, Style.weighted())
        top.addView(Style.iconButton(context, R.drawable.i_chevrons_down, "Scroll for more", Style.surfaceHigh) { onScroll() })
        val close = Style.iconButton(context, R.drawable.i_x, "Close", Style.surfaceHigh) { onClose() }
        top.addView(close)
        Style.gap(close, left = 8)
        addView(top, Style.fill())

        val chips = Style.row(context)
        filterChips.forEach {
            chips.addView(it, Style.weighted(height = Style.dp(context, 42), weight = 1f))
            it.minimumHeight = Style.dp(context, 42)
            Style.gap(it, right = 6)
        }
        chips.addView(smallChip, Style.weighted(height = Style.dp(context, 42), weight = 1.3f))
        smallChip.minimumHeight = Style.dp(context, 42)
        addView(chips, Style.fill())
        Style.gap(chips, top = 14, bottom = 8)

        val video = Style.row(context)
        video.addView(Style.label(context, "Video quality", 14f, Style.dim), Style.weighted())
        qualityChip.minimumHeight = Style.dp(context, 40)
        video.addView(qualityChip, LayoutParams(LayoutParams.WRAP_CONTENT, Style.dp(context, 40)))
        addView(video, Style.fill())
        Style.gap(video, bottom = 8)
        choiceChips.forEach {
            it.minimumHeight = Style.dp(context, 40)
            choices.addView(it, Style.weighted(height = Style.dp(context, 40)))
            Style.gap(it, right = 6)
        }
        addView(choices, Style.fill())
        Style.gap(choices, bottom = 10)

        val more = Style.row(context)
        more.addView(Style.label(context, "Also next pages", 14f, Style.dim), Style.weighted())
        pagesChip.minimumHeight = Style.dp(context, 40)
        more.addView(pagesChip, LayoutParams(LayoutParams.WRAP_CONTENT, Style.dp(context, 40)))
        addView(more, Style.fill())
        Style.gap(more, bottom = 8)

        val grid = GridView(context).apply {
            numColumns = 2
            horizontalSpacing = Style.dp(context, 8)
            verticalSpacing = Style.dp(context, 8)
            selector = ColorDrawable(Color.TRANSPARENT)
            isVerticalScrollBarEnabled = false
            adapter = this@Picker.adapter
            setOnItemClickListener { _, _, position, _ ->
                val url = shown[position].url
                if (!selected.remove(url)) selected.add(url)
                refresh()
            }
        }
        val middle = FrameLayout(context)
        middle.addView(grid)
        empty.gravity = Gravity.CENTER
        middle.addView(empty, FrameLayout.LayoutParams(-1, -1))
        addView(middle, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        addView(allButton, LayoutParams(LayoutParams.MATCH_PARENT, Style.dp(context, 54)))
        Style.gap(allButton, top = 12)
        val bottom = Style.row(context)
        bottom.addView(selectButton, Style.weighted(height = Style.dp(context, 50)))
        bottom.addView(downloadButton, Style.weighted(height = Style.dp(context, 50), weight = 1.5f))
        Style.gap(downloadButton, left = 8)
        addView(bottom, Style.fill())
        Style.gap(bottom, top = 8)
        refresh()
    }

    fun add(found: List<Found>, first: Boolean = false) {
        // Once yt-dlp has the page's video, the raw player and network files are the same thing again.
        if (first && found.isNotEmpty()) {
            engineFound = true
            items.values.filter { it.player }.forEach { selected.remove(it.url) }
        }
        if (first) {
            val merged = LinkedHashMap<String, Found>()
            found.forEach { merged[it.url] = it }
            items.forEach { (url, item) -> if (url !in merged) merged[url] = item }
            items.clear()
            items.putAll(merged)
        } else {
            found.forEach { if (it.url !in items) items[it.url] = it }
        }
        refresh()
    }

    /** Hides addresses that turned out to be one quality of a stream already listed. */
    fun cover(urls: List<String>) {
        covered.addAll(urls)
        selected.removeAll(urls.toSet())
        refresh()
    }

    private fun toggleAll() {
        val urls = shown.map { it.url }
        if (selected.containsAll(urls)) selected.removeAll(urls.toSet()) else selected.addAll(urls)
        refresh()
    }

    private fun words(pill: LinearLayout) = pill.getChildAt(pill.childCount - 1) as TextView

    private fun chip(pill: LinearLayout, on: Boolean) {
        pill.background = Style.box(context, if (on) Style.text else Style.surfaceHigh, 24)
        words(pill).setTextColor(if (on) Color.BLACK else Style.text)
        words(pill).textSize = 14f
        pill.setPadding(0, 0, 0, 0)
    }

    private fun listed(it: Found) = it.url !in covered && !(engineFound && it.player) && (showSmall || !it.isSmall)

    /** Every video there is, one entry each, whatever the filter shows. */
    private fun videos() = items.values.filter { listed(it) && it.kind != Kind.IMAGE }

    private fun refresh() {
        shown = items.values.filter {
            listed(it) && when (filter) {
                Filter.ALL -> true
                Filter.VIDEOS -> it.kind != Kind.IMAGE
                Filter.IMAGES -> it.kind == Kind.IMAGE
            }
        }
        filterChips.forEachIndexed { i, pill -> chip(pill, Filter.values()[i] == filter) }
        chip(smallChip, showSmall)
        qualityChip.minimumHeight = Style.dp(context, 40)
        words(smallChip).text = if (showSmall) "Icons on" else "Icons off"
        words(qualityChip).text = Videos.name(quality)
        words(pagesChip).text = if (pages == 0) "Off" else "$pages pages"
        chip(pagesChip, pages > 0)
        val count = videos().size
        val all = if (pages > 0) "All videos, $pages more pages" else "All videos ($count)"
        words(allButton).text = all
        allButton.contentDescription = all
        allButton.alpha = if (count == 0) 0.45f else 1f
        choices.visibility = if (choosing) View.VISIBLE else View.GONE
        choiceChips.forEachIndexed { i, pill -> chip(pill, Videos.qualities[i] == quality) }
        title.text = if (shown.size == 1) "1 item" else "${shown.size} items"
        status.text = note.ifEmpty { "${selected.size} selected" }
        empty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        words(selectButton).text =
            if (shown.isNotEmpty() && shown.all { it.url in selected }) "Clear" else "Select all"
        val label = if (selected.isEmpty()) "Download" else "Download ${selected.size}"
        words(downloadButton).text = label
        downloadButton.contentDescription = label
        downloadButton.alpha = if (selected.isEmpty()) 0.45f else 1f
        adapter.notifyDataSetChanged()
    }

    private inner class Cells : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val cell = convertView as? Cell ?: Cell(context)
            cell.bind(shown[position])
            return cell
        }
    }

    private inner class Cell(context: Context) : FrameLayout(context) {
        private val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        private val placeholder = Style.icon(context, R.drawable.i_image, Style.dim, 34)
        private val caption = Style.label(context, "", 13f, Style.text, "Medium")
        private val mark = ImageView(context)
        private val ring = View(context)

        init {
            background = Style.box(context, Style.surface, 20)
            clipToOutline = true
            addView(placeholder, LayoutParams(Style.dp(context, 34), Style.dp(context, 34), Gravity.CENTER))
            addView(image, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            caption.maxLines = 2
            val p = Style.dp(context, 10)
            caption.setPadding(p, p * 3, p, p)
            caption.background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0xE6000000.toInt())
            )
            addView(caption, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
            addView(ring, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            val size = Style.dp(context, 30)
            val inset = Style.dp(context, 10)
            mark.setPadding(size / 5, size / 5, size / 5, size / 5)
            addView(mark, LayoutParams(size, size, Gravity.TOP or Gravity.END).apply { setMargins(0, inset, inset, 0) })
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            super.onMeasure(widthMeasureSpec, widthMeasureSpec)
        }

        fun bind(item: Found) {
            val preview = item.thumb ?: if (item.kind == Kind.IMAGE) item.url else null
            placeholder.setImageResource(if (item.kind == Kind.IMAGE) R.drawable.i_image else R.drawable.i_film)
            Thumbs.load(image, preview, referer, userAgent)
            caption.text = when (item.kind) {
                Kind.IMAGE -> if (item.width > 0) "Image ${item.width} × ${item.height}" else "Image"
                Kind.STREAM -> "Stream: ${item.title}"
                else -> "Video: ${item.title}"
            }
            val on = item.url in selected
            contentDescription = (if (on) "Selected " else "") + caption.text
            mark.setImageResource(if (on) R.drawable.i_check else 0)
            mark.imageTintList = android.content.res.ColorStateList.valueOf(Style.onAccent)
            mark.background = Style.box(context, if (on) Style.accent else 0x99000000.toInt(), 15).apply {
                if (!on) setStroke(Style.dp(context, 2), Color.WHITE)
            }
            ring.background = if (on) GradientDrawable().apply {
                cornerRadius = Style.dp(context, 20).toFloat()
                setStroke(Style.dp(context, 3), Style.accent)
            } else null
        }
    }
}
