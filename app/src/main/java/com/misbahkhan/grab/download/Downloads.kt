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
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** The queue. Two downloads run at once, the list survives an app restart. */
object Downloads {
    val tasks = CopyOnWriteArrayList<Task>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val running = HashMap<String, Future<*>>()
    private val pool = ThreadPoolExecutor(
        Settings.DEFAULT_AT_ONCE, Settings.DEFAULT_AT_ONCE, 0L, TimeUnit.MILLISECONDS, LinkedBlockingQueue(),
    )
    private val main = Handler(Looper.getMainLooper())
    private lateinit var app: Context
    private var store: File? = null

    fun load(context: Context) {
        app = context.applicationContext
        setAtOnce(Settings.atOnce(app))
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

    /** How many downloads run together. Applies to the queue straight away. */
    fun setAtOnce(n: Int) {
        // The maximum may never be under the core size, so the order depends on the direction.
        if (n > pool.maximumPoolSize) {
            pool.maximumPoolSize = n
            pool.corePoolSize = n
        } else {
            pool.corePoolSize = n
            pool.maximumPoolSize = n
        }
    }

    val speed: Long get() = tasks.filter { it.status == Status.RUNNING }.sumOf { it.speed }

    fun observe(listener: () -> Unit) = listeners.add(listener)
    fun forget(listener: () -> Unit) = listeners.remove(listener)

    val activeCount: Int get() = tasks.count { it.status == Status.QUEUED || it.status == Status.RUNNING }

    fun add(items: List<Found>, pageUrl: String, userAgent: String, quality: Int) {
        val added = items.map {
            val engine = it.kind == Kind.PAGE || it.kind == Kind.STREAM
            val url = it.urlFor(quality)
            Task(UUID.randomUUID().toString(), url, it.fallback, it.title, pageUrl, userAgent, engine, quality)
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
        task.speed = 0
        if (task.engine) {
            YoutubeDL.getInstance().destroyProcessById(task.id)
            Runner.killHelpers(task)
        }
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
                task.speed = 0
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
