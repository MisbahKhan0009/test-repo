package com.misbahkhan.grab

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.media.MediaScannerConnection
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Toast
import com.misbahkhan.grab.download.Downloads
import com.misbahkhan.grab.download.Status
import com.misbahkhan.grab.download.Task
import com.misbahkhan.grab.media.Videos
import com.misbahkhan.grab.ui.GrainBackground
import com.misbahkhan.grab.ui.Style
import java.io.File

class DownloadsActivity : Activity() {

    private var rows: List<Task> = emptyList()
    private val adapter = Rows()
    private val changed: () -> Unit = { refresh() }
    private lateinit var empty: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = Style.column(this)
        page.background = GrainBackground()
        val pad = Style.dp(this, 14)
        page.setPadding(pad, pad, pad, pad)

        val top = Style.row(this)
        top.addView(Style.iconButton(this, R.drawable.i_arrow_left, "Back", Style.surfaceHigh) { finish() })
        val title = Style.label(this, "Downloads", 28f, Style.text, "Bold")
        top.addView(title, Style.weighted())
        Style.gap(title, left = 14)
        top.addView(Style.iconButton(this, R.drawable.i_trash_2, "Clear finished", Style.surfaceHigh) {
            Downloads.tasks.filter { it.status == Status.DONE }.forEach { Downloads.remove(it) }
        })
        page.addView(top, Style.fill())

        val list = ListView(this).apply {
            divider = null
            dividerHeight = Style.dp(context, 10)
            isVerticalScrollBarEnabled = false
            adapter = this@DownloadsActivity.adapter
        }
        val middle = FrameLayout(this)
        middle.addView(list)
        val none = Style.label(this, "Files you download will show here", 16f, Style.dim)
        none.gravity = Gravity.CENTER
        middle.addView(none, FrameLayout.LayoutParams(-1, -1))
        empty = none
        page.addView(middle, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        Style.gap(middle, top = 16)
        setContentView(page)
    }

    override fun onResume() {
        super.onResume()
        Downloads.observe(changed)
        refresh()
    }

    override fun onPause() {
        Downloads.forget(changed)
        super.onPause()
    }

    private fun refresh() {
        rows = Downloads.tasks.toList()
        empty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged()
    }

    private fun openFile(task: Task) {
        val path = task.file ?: return
        if (path.startsWith("content://")) {
            val uri = Uri.parse(path)
            val there = try { contentResolver.openInputStream(uri)?.use { true } ?: false } catch (e: Exception) { false }
            if (there) view(uri) else Toast.makeText(this, "The file is no longer there", Toast.LENGTH_SHORT).show()
            return
        }
        if (!File(path).exists()) {
            Toast.makeText(this, "The file is no longer there", Toast.LENGTH_SHORT).show()
            return
        }
        MediaScannerConnection.scanFile(this, arrayOf(path), null) { _, found ->
            runOnUiThread {
                if (found == null) Toast.makeText(this, "Saved at $path", Toast.LENGTH_LONG).show() else view(found)
            }
        }
    }

    private fun view(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, contentResolver.getType(uri) ?: "*/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "No app can open this file", Toast.LENGTH_SHORT).show()
        }
    }

    private inner class Rows : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = rows[position].id.hashCode().toLong()
        override fun hasStableIds() = true

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val task = rows[position]
            val context = this@DownloadsActivity
            val card = Style.column(context)
            card.background = Style.box(context, Style.surface, 22)
            val pad = Style.dp(context, 14)
            card.setPadding(pad, pad, pad, pad)

            val line = Style.row(context)
            val words = Style.column(context)
            words.addView(Style.label(context, task.title, 16f, Style.text, "Medium"), Style.fill())
            val state = when (task.status) {
                Status.QUEUED -> "Waiting"
                Status.RUNNING -> "Downloading, ${task.progress}%" +
                    if (task.speed > 0) " at ${Videos.speedText(task.speed)}" else ""
                Status.PAUSED -> "Paused at ${task.progress}%"
                Status.DONE -> "Saved in Download/Grab"
                Status.FAILED -> "Failed: ${task.message}"
            }
            val detail = Style.label(context, state, 14f, if (task.status == Status.FAILED) Style.accent else Style.dim)
            detail.maxLines = 4
            words.addView(detail, Style.fill())
            Style.gap(detail, top = 6)
            line.addView(words, Style.weighted())
            Style.gap(words, right = 10)

            fun action(res: Int, name: String, run: () -> Unit) {
                val button = Style.iconButton(context, res, name, Style.surfaceHigh, size = 42) { run() }
                line.addView(button)
                Style.gap(button, left = 6)
            }
            when (task.status) {
                Status.QUEUED, Status.RUNNING -> action(R.drawable.i_pause, "Pause") { Downloads.pause(task) }
                Status.PAUSED -> action(R.drawable.i_play, "Resume") { Downloads.resume(task) }
                Status.FAILED -> action(R.drawable.i_rotate_ccw, "Retry") { Downloads.resume(task) }
                Status.DONE -> action(R.drawable.i_external_link, "Open") { openFile(task) }
            }
            action(R.drawable.i_x, if (task.status == Status.DONE) "Remove from list" else "Cancel") {
                Downloads.remove(task)
            }
            card.addView(line, Style.fill())

            if (task.status != Status.DONE && task.status != Status.FAILED) {
                val track = LinearLayout(context)
                track.background = Style.box(context, Style.surfaceHigh, 3)
                track.weightSum = 100f
                val bar = View(context)
                bar.background = Style.box(context, Style.accent, 3)
                track.addView(bar, LinearLayout.LayoutParams(0, -1, task.progress.toFloat()))
                card.addView(track, Style.fill(Style.dp(context, 6)))
                Style.gap(track, top = 12)
            }
            return card
        }
    }
}
