package com.misbahkhan.grab.ui

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.misbahkhan.grab.media.Found
import com.misbahkhan.grab.media.Kind

/** Full screen list of what was found, with single, multiple and select all. */
class Picker(
    context: Context,
    private val referer: String,
    private val userAgent: String,
    private val onDownload: (List<Found>) -> Unit,
    private val onScroll: () -> Unit,
    private val onClose: () -> Unit,
) : LinearLayout(context) {

    private enum class Filter(val label: String) { ALL("All"), VIDEOS("Videos"), IMAGES("Images") }

    private val items = LinkedHashMap<String, Found>()
    private val selected = LinkedHashSet<String>()
    private var shown = emptyList<Found>()
    private var filter = Filter.ALL
    private var showSmall = false

    private val status = Style.label(context, "", 13f, Style.dim)
    private val filterButtons = Filter.values().map { f ->
        Style.button(context, f.label) { filter = f; refresh() }
    }
    private val smallButton = Style.button(context, "Small: hidden") { showSmall = !showSmall; refresh() }
    private val selectButton = Style.button(context, "Select all") { toggleAll() }
    private val downloadButton = Style.button(context, "Download", filled = true) {
        val chosen = items.values.filter { it.url in selected }
        if (chosen.isNotEmpty()) onDownload(chosen)
    }
    private val adapter = Cells()

    init {
        orientation = VERTICAL
        background = GrainBackground()
        isClickable = true
        val pad = Style.dp(context, 12)
        setPadding(pad, pad, pad, pad)

        val top = Style.row(context)
        top.addView(Style.label(context, "Found on this page", 20f), Style.weighted())
        top.addView(Style.button(context, "Scroll for more") { onScroll() })
        top.addView(Style.button(context, "Close") { onClose() })
        Style.gap(top.getChildAt(2), left = 8)
        addView(top)

        val filters = Style.row(context)
        (filterButtons + smallButton).forEach {
            filters.addView(it, Style.weighted())
            Style.gap(it, right = 6)
        }
        addView(filters)
        Style.gap(filters, top = 10)

        addView(status)
        Style.gap(status, top = 8, bottom = 8)

        val grid = GridView(context).apply {
            numColumns = 3
            horizontalSpacing = Style.dp(context, 6)
            verticalSpacing = Style.dp(context, 6)
            selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
            adapter = this@Picker.adapter
            setOnItemClickListener { _, _, position, _ ->
                val url = shown[position].url
                if (!selected.remove(url)) selected.add(url)
                refresh()
            }
        }
        addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        val bottom = Style.row(context)
        bottom.addView(selectButton, Style.weighted())
        bottom.addView(downloadButton, Style.weighted(weight = 1.6f))
        Style.gap(downloadButton, left = 8)
        addView(bottom)
        Style.gap(bottom, top = 8)
        refresh()
    }

    fun add(found: List<Found>, first: Boolean = false) {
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

    var note = ""
        set(value) {
            field = value
            refresh()
        }

    private fun toggleAll() {
        val urls = shown.map { it.url }
        if (selected.containsAll(urls)) selected.removeAll(urls.toSet()) else selected.addAll(urls)
        refresh()
    }

    private fun refresh() {
        shown = items.values.filter {
            (showSmall || !it.isSmall) && when (filter) {
                Filter.ALL -> true
                Filter.VIDEOS -> it.kind != Kind.IMAGE
                Filter.IMAGES -> it.kind == Kind.IMAGE
            }
        }
        filterButtons.forEachIndexed { i, button ->
            val on = Filter.values()[i] == filter
            button.background = Style.box(context, if (on) Style.text else Style.surfaceHigh)
            button.setTextColor(if (on) Color.BLACK else Style.text)
        }
        smallButton.text = if (showSmall) "Small: shown" else "Small: hidden"
        val count = "${shown.size} shown, ${selected.size} selected"
        status.text = if (note.isEmpty()) count else "$count. $note"
        selectButton.text = if (shown.isNotEmpty() && shown.all { it.url in selected }) "Clear" else "Select all"
        downloadButton.text = if (selected.isEmpty()) "Download" else "Download ${selected.size}"
        downloadButton.alpha = if (selected.isEmpty()) 0.4f else 1f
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
        private val caption: TextView = Style.label(context, "", 11f).apply {
            setBackgroundColor(Color.argb(190, 0, 0, 0))
            val p = Style.dp(context, 6)
            setPadding(p, p / 2, p, p / 2)
        }
        private val mark = Style.label(context, "", 14f, Color.BLACK).apply { gravity = Gravity.CENTER }

        init {
            background = Style.box(context, Style.surface, 10)
            clipToOutline = true
            addView(image, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            addView(caption, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
            val size = Style.dp(context, 26)
            addView(mark, LayoutParams(size, size, Gravity.TOP or Gravity.END).apply {
                setMargins(0, size / 4, size / 4, 0)
            })
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            super.onMeasure(widthMeasureSpec, widthMeasureSpec)
        }

        fun bind(item: Found) {
            val preview = item.thumb ?: if (item.kind == Kind.IMAGE) item.url else null
            Thumbs.load(image, preview, referer, userAgent)
            val type = when (item.kind) {
                Kind.IMAGE -> if (item.width > 0) "${item.width} x ${item.height}" else "Image"
                Kind.VIDEO -> "Video"
                Kind.STREAM -> "Stream"
                Kind.PAGE -> "Video"
            }
            caption.text = if (item.kind == Kind.IMAGE) type else "$type: ${item.title}"
            val on = item.url in selected
            mark.text = if (on) "✓" else ""
            mark.background = Style.box(context, if (on) Style.accent else Color.argb(150, 80, 80, 80), 13)
            image.alpha = if (on) 0.6f else 1f
        }
    }
}
