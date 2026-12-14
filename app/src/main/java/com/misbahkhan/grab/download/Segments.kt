package com.misbahkhan.grab.download

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.util.concurrent.atomic.AtomicLongArray
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * Downloads one file as several byte ranges at once. How far each range got is kept beside
 * the file, so a paused download carries on where it stopped.
 */
class Segments(
    private val part: File,
    private val total: Long,
    count: Int,
    private val open: (from: Long, to: Long) -> HttpURLConnection,
) {
    private val state = File(part.path + ".segments")
    private val starts: LongArray
    private val ends: LongArray
    private val done: AtomicLongArray

    init {
        val saved = try {
            state.readLines().takeIf { it.first().toLong() == total && part.length() == total }?.drop(1)
                ?.map { line -> line.split(' ').map(String::toLong) }
        } catch (e: Exception) {
            null
        }
        if (saved != null) {
            starts = LongArray(saved.size) { saved[it][0] }
            ends = LongArray(saved.size) { saved[it][1] }
            done = AtomicLongArray(LongArray(saved.size) { saved[it][2] })
        } else {
            val size = total / count
            starts = LongArray(count) { it * size }
            ends = LongArray(count) { if (it == count - 1) total - 1 else (it + 1) * size - 1 }
            done = AtomicLongArray(count)
            RandomAccessFile(part, "rw").use { it.setLength(total) }
        }
    }

    private fun received(): Long = (0 until done.length()).sumOf { done.get(it) }

    private fun save() {
        state.writeText("$total\n" + starts.indices.joinToString("\n") { "${starts[it]} ${ends[it]} ${done.get(it)}" })
    }

    /** Returns when every range is in, or when [active] turns false. */
    fun run(active: () -> Boolean, report: (received: Long) -> Unit) {
        val failure = AtomicReference<Exception?>(null)
        val workers = starts.indices.map { i ->
            thread(name = "segment-$i") {
                var attempt = 0
                while (active() && failure.get() == null && starts[i] + done.get(i) <= ends[i]) {
                    try {
                        fetch(i, active)
                    } catch (e: Exception) {
                        if (++attempt >= 4) failure.set(e) else Thread.sleep(1000L * attempt)
                    }
                }
            }
        }
        var saved = 0L
        while (workers.any { it.isAlive }) {
            try {
                Thread.sleep(200)
            } catch (e: InterruptedException) {
                // Pausing interrupts this thread; the workers see it through active().
                break
            }
            report(received())
            if (System.currentTimeMillis() - saved > 1000) {
                save()
                saved = System.currentTimeMillis()
            }
        }
        Thread.interrupted()
        workers.forEach { it.join(35_000) }
        save()
        if (active()) {
            failure.get()?.let { throw it }
            if (received() < total) throw IOException("Connection dropped")
            state.delete()
        }
    }

    private fun fetch(i: Int, active: () -> Boolean) {
        val connection = open(starts[i] + done.get(i), ends[i])
        try {
            if (connection.responseCode != 206) throw IOException("Server answered ${connection.responseCode}")
            RandomAccessFile(part, "rw").use { file ->
                file.seek(starts[i] + done.get(i))
                connection.inputStream.use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (active()) {
                        val left = ends[i] - starts[i] - done.get(i) + 1
                        if (left <= 0) break
                        val n = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                        if (n < 0) break
                        file.write(buffer, 0, n)
                        done.addAndGet(i, n.toLong())
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
    }
}
