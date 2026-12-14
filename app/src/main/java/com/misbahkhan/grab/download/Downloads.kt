package com.misbahkhan.grab.download

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.misbahkhan.grab.media.Found
import com.misbahkhan.grab.media.Kind
import com.yausername.youtubedl_android.YoutubeDL
import org.json.JSONArray
import java.io.File
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** The queue. Two downloads run at once, the list survives an app restart. */
object Downloads {
    val tasks = CopyOnWriteArrayList<Task>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val running = HashMap<String, Future<*>>()
    private val pool = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())
    private lateinit var app: Context
    private var store: File? = null

    fun load(context: Context) {
        app = context.applicationContext
        val file = File(app.filesDir, "downloads.json")
        store = file
        try {
            val array = JSONArray(file.readText())
            for (i in 0 until array.length()) {
                val task = Task.fromJson(array.getJSONObject(i))
                if (task.status == Status.RUNNING || task.status == Status.QUEUED) task.status = Status.PAUSED
                tasks.add(task)
            }
        } catch (e: Exception) {
            // No saved list yet, or an unreadable one: start empty.
        }
    }

    fun observe(listener: () -> Unit) = listeners.add(listener)
    fun forget(listener: () -> Unit) = listeners.remove(listener)

    val activeCount: Int get() = tasks.count { it.status == Status.QUEUED || it.status == Status.RUNNING }

    fun add(items: List<Found>, pageUrl: String, userAgent: String) {
        val added = items.map {
            val engine = it.kind == Kind.PAGE || it.kind == Kind.STREAM
            Task(UUID.randomUUID().toString(), it.url, it.fallback, it.title, pageUrl, userAgent, engine)
        }
        tasks.addAll(0, added)
        added.forEach { submit(it) }
        changed()
    }

    fun resume(task: Task) {
        if (task.status == Status.PAUSED || task.status == Status.FAILED) {
            task.status = Status.QUEUED
            task.message = ""
            submit(task)
            changed()
        }
    }

    fun pause(task: Task) {
        if (task.status != Status.QUEUED && task.status != Status.RUNNING) return
        task.status = Status.PAUSED
        stop(task)
        changed()
    }

    fun remove(task: Task) {
        task.status = Status.PAUSED
        stop(task)
        tasks.remove(task)
        Runner.staging(app, task).deleteRecursively()
        changed()
    }

    private fun stop(task: Task) {
        synchronized(running) { running.remove(task.id)?.cancel(true) }
        if (task.engine) YoutubeDL.getInstance().destroyProcessById(task.id)
    }

    private fun submit(task: Task) {
        startService()
        val attempt = ++task.attempt
        synchronized(running) {
            running[task.id] = pool.submit {
                if (task.status != Status.QUEUED || task.attempt != attempt) return@submit
                task.status = Status.RUNNING
                changed()
                try {
                    Runner(app, task) { changed(save = false) }.run()
                    if (task.status == Status.RUNNING && task.attempt == attempt) {
                        task.status = Status.DONE
                        task.progress = 100
                        task.message = ""
                    }
                } catch (e: Exception) {
                    if (task.status == Status.RUNNING && task.attempt == attempt) {
                        task.status = Status.FAILED
                        task.message = readable(e)
                    }
                }
                changed()
            }
        }
    }

    private fun readable(e: Exception): String {
        val text = e.message ?: e.javaClass.simpleName
        val error = text.lineSequence().lastOrNull { it.startsWith("ERROR:") }
        return (error ?: text).trim().take(300)
    }

    private fun startService() {
        val intent = Intent(app, DownloadService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(intent) else app.startService(intent)
        } catch (e: Exception) {
            // Android refuses to start it from the background; the download still runs.
        }
    }

    @Synchronized
    private fun save() {
        val array = JSONArray()
        tasks.forEach { array.put(it.toJson()) }
        store?.writeText(array.toString())
    }

    private fun changed(save: Boolean = true) {
        if (save) save()
        main.post { listeners.forEach { it() } }
    }
}
