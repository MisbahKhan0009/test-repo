package app.unsaid.platform

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import app.unsaid.data.Audio
import app.unsaid.data.AudioStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PlayerState(
    val durationMs: Long = 0,
    val positionMs: Long = 0,
    val isPlaying: Boolean = false,
    val error: Boolean = false,
)

/** Streams decrypted PCM straight to AudioTrack with bounded memory. Never auto-plays. */
class PcmPlayer(private val store: AudioStore) {
    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private var fileId: String? = null
    private var totalBytes = 0L
    @Volatile private var paused = true
    @Volatile private var stopFlag = false
    @Volatile private var seekBytes = -1L
    @Volatile private var posBytes = 0L
    private var thread: Thread? = null

    fun load(id: String) {
        release()
        fileId = id
        try {
            totalBytes = store.pcmLength(id)
            _state.value = PlayerState(durationMs = Audio.durationMs(totalBytes))
        } catch (e: Exception) { _state.value = PlayerState(error = true) }
    }

    @Synchronized
    fun play() {
        if (fileId == null || _state.value.error) return
        if (posBytes >= totalBytes) posBytes = 0
        paused = false
        if (thread?.isAlive != true) startThread()
        _state.value = _state.value.copy(isPlaying = true)
    }

    fun pause() { paused = true; _state.value = _state.value.copy(isPlaying = false) }

    fun seekTo(ms: Long) {
        val b = (ms.coerceIn(0, _state.value.durationMs) * Audio.BYTES_PER_SECOND / 1000) and 1L.inv()
        posBytes = b
        seekBytes = b
        _state.value = _state.value.copy(positionMs = Audio.durationMs(b))
    }

    private fun startThread() {
        val id = fileId ?: return
        stopFlag = false
        thread = Thread({
            var track: AudioTrack? = null
            var reader: app.unsaid.security.ChunkedFileReader? = null
            try {
                reader = store.openReader(id)
                val minBuf = AudioTrack.getMinBufferSize(Audio.SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
                track = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(Audio.SAMPLE_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setBufferSizeInBytes(maxOf(minBuf, Audio.BYTES_PER_SECOND / 4))
                    .setTransferMode(AudioTrack.MODE_STREAM).build()
                var pos = posBytes
                var headBase = 0
                var baseBytes = pos
                val buf = ByteArray(4096)
                fun reportPos() {
                    val played = (track.playbackHeadPosition - headBase).coerceAtLeast(0) * 2L
                    posBytes = minOf(baseBytes + played, totalBytes)
                    _state.value = _state.value.copy(positionMs = Audio.durationMs(posBytes))
                }
                while (!stopFlag) {
                    val s = seekBytes
                    if (s >= 0) {
                        seekBytes = -1
                        track.pause(); track.flush()
                        pos = s; baseBytes = s; headBase = track.playbackHeadPosition
                    }
                    if (paused) {
                        if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.pause()
                        reportPos(); Thread.sleep(40); continue
                    }
                    if (track.playState != AudioTrack.PLAYSTATE_PLAYING) track.play()
                    val n = reader.read(pos, buf, 0, buf.size)
                    if (n <= 0) break
                    track.write(buf, 0, n); pos += n
                    reportPos()
                }
                if (!stopFlag && !paused && seekBytes < 0) {
                    // let buffered audio finish, then report the end
                    var guard = 0
                    while (!stopFlag && guard++ < 100 && baseBytes + (track.playbackHeadPosition - headBase) * 2L < totalBytes) Thread.sleep(30)
                    posBytes = 0
                    _state.value = _state.value.copy(isPlaying = false, positionMs = _state.value.durationMs)
                    paused = true
                }
            } catch (e: Exception) {
                _state.value = _state.value.copy(isPlaying = false, error = true)
            } finally {
                runCatching { track?.stop() }; track?.release(); runCatching { reader?.close() }
            }
        }, "unsaid-player").also { it.start() }
    }

    /** Stops playback and frees the audio device and decrypted buffers. */
    fun release() {
        stopFlag = true
        runCatching { thread?.join(1500) }
        thread = null; posBytes = 0; seekBytes = -1; paused = true
        _state.value = PlayerState(durationMs = _state.value.durationMs)
    }
}
