package app.unsaid.platform

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import app.unsaid.data.Audio
import app.unsaid.data.AudioStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface RecState {
    data object Idle : RecState
    data object Recording : RecState
    data object Paused : RecState
    /** Finished (by the user, an interruption, or backgrounding). Audio so far is encrypted and awaiting Save/Discard. */
    data class Stopped(val fileId: String, val durationMs: Long, val interrupted: Boolean) : RecState
    data class Failed(val message: String) : RecState
}

/**
 * Foreground-only recorder. Raw PCM from AudioRecord is encrypted *as it is captured* (ChunkedEncryptOutputStream),
 * so no plaintext audio is ever written to disk. Only one recording can exist per instance; the UI layer
 * owns a single instance, and [release] always frees the microphone.
 */
class PcmRecorder(private val store: AudioStore) {
    private val _state = MutableStateFlow<RecState>(RecState.Idle)
    val state: StateFlow<RecState> = _state.asStateFlow()
    private val _elapsedMs = MutableStateFlow(0L)
    val elapsedMs: StateFlow<Long> = _elapsedMs.asStateFlow()

    @Volatile private var paused = false
    @Volatile private var stopRequested = false
    @Volatile private var interrupted = false
    private var thread: Thread? = null
    private var fileId: String? = null
    @Volatile private var bytes = 0L

    @Synchronized
    @SuppressLint("MissingPermission") // permission is requested by the UI immediately before start()
    fun start() {
        if (thread != null) return // never two simultaneous recordings
        val minBuf = AudioRecord.getMinBufferSize(Audio.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) { _state.value = RecState.Failed("This device can’t record audio right now."); return }
        val rec = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC, Audio.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, minBuf * 4,
            )
        } catch (e: Exception) { _state.value = RecState.Failed("The microphone isn’t available."); return }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release(); _state.value = RecState.Failed("The microphone isn’t available."); return
        }
        val id = AudioStore.newId()
        val out = try { store.openWriter(id) } catch (e: Exception) {
            rec.release(); _state.value = RecState.Failed("Couldn’t prepare secure storage."); return
        }
        fileId = id; bytes = 0; paused = false; stopRequested = false; interrupted = false
        _elapsedMs.value = 0
        _state.value = RecState.Recording
        thread = Thread({
            val buf = ByteArray(minBuf)
            var failed = false
            try {
                while (!stopRequested) {
                    if (paused) {
                        if (rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) rec.stop()
                        Thread.sleep(40); continue
                    }
                    if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) rec.startRecording()
                    val n = rec.read(buf, 0, buf.size)
                    if (n > 0) { out.write(buf, 0, n); bytes += n; _elapsedMs.value = Audio.durationMs(bytes) }
                    else if (n < 0) { interrupted = true; break }
                }
            } catch (e: Exception) { failed = true } finally {
                runCatching { if (rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) rec.stop() }
                rec.release() // microphone released the moment recording ends
                runCatching { out.close() }
            }
            _state.value = if (failed) {
                store.delete(id); RecState.Failed("Recording stopped unexpectedly.")
            } else RecState.Stopped(id, Audio.durationMs(bytes), interrupted)
        }, "unsaid-recorder").also { it.start() }
    }

    fun pause() { if (_state.value == RecState.Recording) { paused = true; _state.value = RecState.Paused } }
    fun resume() { if (_state.value == RecState.Paused) { paused = false; _state.value = RecState.Recording } }

    /** Stops capture (idempotent) and waits for the encrypted file to be finalised. */
    fun stop() {
        val t = thread ?: return
        stopRequested = true
        runCatching { t.join(3000) }
        thread = null
    }

    /** Stops if needed and deletes the audio. */
    fun discard() {
        stop()
        fileId?.let { store.delete(it) }
        fileId = null; _elapsedMs.value = 0; _state.value = RecState.Idle
    }

    /** Called when the owner goes away. Never leaves the mic open; an unsaved file is left as an orphan to be swept. */
    fun release() { stop() }

    /** After Save, the file belongs to an entry and must no longer be discarded by this recorder. */
    fun markSaved() { fileId = null }
}
