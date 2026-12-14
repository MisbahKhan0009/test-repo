package com.misbahkhan.grab

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.media.MediaScannerConnection
import android.os.Bundle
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
import com.misbahkhan.grab.ui.GrainBackground
import com.misbahkhan.grab.ui.Style
import java.io.File

class DownloadsActivity : Activity() {

    private var rows: List<Task> = emptyList()
    private val adapter = Rows()
    private val changed: () -> Unit = { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = Style.column(this)
        page.background = GrainBackground()
        val pad = Style.dp(this, 12)
        page.setPadding(pad, pad, pad, pad)

        val top = Style.row(this)
        top.addView(Style.label(this, "Downloads", 20f), Style.weighted())
        top.addView(Style.button(this, "Clear finished") {
            Downloads.tasks.filter { it.status == Status.DONE }.forEach { Downloads.remove(it) }
        })
        val close = Style.button(this, "Close") { finish() }
        top.addView(close)
        Style.gap(close, left = 8)
        page.addView(top)

        val list = ListView(this).apply {
            divider = null
            dividerHeight = Style.dp(context, 8)
            adapter = this@DownloadsActivity.adapter
        }
        page.addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        Style.gap(list, top = 12)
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
        adapter.notifyDataSetChanged()
    }

    private fun openFile(task: Task) {
        val path = task.file ?: return
        if (!File(path).exists()) {
            Toast.makeText(this, "The file is no longer there", Toast.LENGTH_SHORT).show()
            return
        }
        MediaScannerConnection.scanFile(this, arrayOf(path), null) { _, uri ->
            runOnUiThread {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, contentResolver.getType(uri) ?: "*/*")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                } catch (e: ActivityNotFoundException) {
                    Toast.makeText(this, "No app can open this file", Toast.LENGTH_SHORT).show()
                } catch (e: NullPointerException) {
                    Toast.makeText(this, "Saved at $path", Toast.LENGTH_LONG).show()
                }
            }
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
            card.background = Style.box(context, Style.surface)
            val pad = Style.dp(context, 12)
            card.setPadding(pad, pad, pad, pad)
            card.addView(Style.label(context, task.title, 15f))

            val state = when (task.status) {
                Status.QUEUED -> "Waiting"
                Status.RUNNING -> "Downloading ${task.progress}%"
                Status.PAUSED -> "Paused at ${task.progress}%"
                Status.DONE -> "Saved in Download/Grab"
                Status.FAILED -> "Failed: ${task.message}"
            }
            val detail = Style.label(context, state, 13f, Style.dim)
            detail.maxLines = 4
            card.addView(detail)

            if (task.status != Status.DONE) {
                val track = FrameLayout(context)
                track.background = Style.box(context, Style.surfaceHigh, 3)
                val fill = View(context)
                fill.background = Style.box(context, Style.accent, 3)
                track.addView(fill, FrameLayout.LayoutParams(0, FrameLayout.LayoutParams.MATCH_PARENT))
                card.addView(track, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Style.dp(context, 6)))
                Style.gap(track, top = 8)
                track.post {
                    fill.layoutParams = fill.layoutParams.apply { width = track.width * task.progress / 100 }
                }
            }

            val actions = Style.row(context)
            fun action(title: String, run: () -> Unit) {
                val button = Style.button(context, title) { run() }
                actions.addView(button)
                Style.gap(button, right = 8)
            }
            when (task.status) {
                Status.QUEUED, Status.RUNNING -> action("Pause") { Downloads.pause(task) }
                Status.PAUSED -> action("Resume") { Downloads.resume(task) }
                Status.FAILED -> action("Retry") { Downloads.resume(task) }
                Status.DONE -> action("Open") { openFile(task) }
            }
            action(if (task.status == Status.DONE) "Remove from list" else "Cancel") { Downloads.remove(task) }
            card.addView(actions)
            Style.gap(actions, top = 8)
            return card
        }
    }
}
