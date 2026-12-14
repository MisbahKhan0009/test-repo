package com.misbahkhan.grab

import android.app.Application
import android.util.Log
import com.misbahkhan.grab.download.Downloads
import com.yausername.aria2c.Aria2c
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Downloads.load(this)
        AdBlock.load(this)
        // First launch unpacks Python and ffmpeg, which takes a few seconds.
        thread(name = "engine-init") {
            try {
                YoutubeDL.getInstance().init(this)
                FFmpeg.getInstance().init(this)
                Aria2c.getInstance().init(this)
            } catch (e: Exception) {
                Log.e("Grab", "yt-dlp failed to start", e)
                engineError = e.message ?: e.toString()
            } finally {
                ready.countDown()
            }
        }
    }

    companion object {
        private val ready = CountDownLatch(1)
        @Volatile private var engineError: String? = null

        /** Blocks a background thread until yt-dlp can be used. */
        fun awaitEngine() {
            ready.await()
            engineError?.let { throw IllegalStateException("yt-dlp failed to start: $it") }
        }
    }
}
