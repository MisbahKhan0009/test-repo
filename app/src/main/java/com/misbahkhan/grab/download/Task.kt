package com.misbahkhan.grab.download

import org.json.JSONObject

enum class Status { QUEUED, RUNNING, PAUSED, DONE, FAILED }

class Task(
    val id: String,
    val url: String,
    val fallback: String?,
    val title: String,
    val referer: String,
    val userAgent: String,
    /** True when yt-dlp does the work, false for a plain file download. */
    val engine: Boolean,
    /** Wanted video height, 0 for the best there is, -1 for Auto. */
    val quality: Int = -1,
) {
    /** Bytes a second while running. */
    @Volatile var speed = 0L
    @Volatile var status = Status.QUEUED
    /** Goes up each time the task is queued, so an older run knows to stop. */
    @Volatile var attempt = 0
    @Volatile var progress = 0
    @Volatile var message = ""
    @Volatile var file: String? = null

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("url", url).put("fallback", fallback ?: "").put("title", title)
        .put("referer", referer).put("userAgent", userAgent).put("engine", engine)
        .put("status", status.name).put("progress", progress).put("message", message)
        .put("file", file ?: "").put("quality", quality)

    companion object {
        fun fromJson(o: JSONObject) = Task(
            o.getString("id"), o.getString("url"), o.optString("fallback").ifEmpty { null },
            o.optString("title"), o.optString("referer"), o.optString("userAgent"),
            o.optBoolean("engine"), o.optInt("quality", -1),
        ).also {
            it.status = Status.valueOf(o.optString("status", "PAUSED"))
            it.progress = o.optInt("progress")
            it.message = o.optString("message")
            it.file = o.optString("file").ifEmpty { null }
        }
    }
}
