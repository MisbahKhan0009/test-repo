package app.unsaid.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.LifecycleEventEffect
import app.unsaid.AppContainer
import app.unsaid.UnlockedSession
import app.unsaid.data.JournalRepository
import app.unsaid.data.Mood
import app.unsaid.platform.PcmPlayer
import app.unsaid.platform.PcmRecorder
import app.unsaid.platform.RecState
import app.unsaid.ui.components.AudioPlayerCard
import app.unsaid.ui.components.ConfirmDialog
import app.unsaid.ui.components.GhostButton
import app.unsaid.ui.components.MoodPicker
import app.unsaid.ui.components.PrimaryButton
import app.unsaid.ui.components.SecondaryButton
import app.unsaid.ui.components.TopBar
import app.unsaid.ui.components.UnsaidTextField
import app.unsaid.ui.nav.sessionVm
import app.unsaid.ui.theme.AmbientBackground
import app.unsaid.ui.theme.LocalReduceMotion
import app.unsaid.ui.theme.SignatureGradient
import app.unsaid.ui.theme.U
import app.unsaid.util.DateLabels
import kotlinx.coroutines.launch

class RecorderViewModel(private val journal: JournalRepository, audio: app.unsaid.data.AudioStore) : ViewModel() {
    val recorder = PcmRecorder(audio)
    val player = PcmPlayer(audio)
    var title by mutableStateOf(""); private set
    var mood by mutableStateOf<Mood?>(null); private set
    var saved by mutableStateOf(false); private set
    var saveError by mutableStateOf(false); private set
    var backgroundedNotice by mutableStateOf(false); private set
    private var loadedFile: String? = null

    fun onTitle(v: String) { title = v }
    fun onMood(m: Mood?) { mood = m }

    fun start() { player.release(); loadedFile = null; backgroundedNotice = false; recorder.start() }
    fun stop() = recorder.stop()

    /** Leaving the foreground ends the recording (no background microphone use in the MVP). */
    fun onBackgrounded() {
        val s = recorder.state.value
        if (s == RecState.Recording || s == RecState.Paused) { recorder.stop(); backgroundedNotice = true }
        player.pause()
    }

    fun prepareReview(fileId: String) { if (loadedFile != fileId) { loadedFile = fileId; player.load(fileId) } }

    fun togglePlay() { if (player.state.value.isPlaying) player.pause() else player.play() }

    fun save() {
        val s = recorder.state.value as? RecState.Stopped ?: return
        player.release()
        viewModelScope.launch {
            try {
                journal.saveAudio(s.fileId, s.durationMs, title, mood)
                recorder.markSaved(); saved = true
            } catch (e: Exception) { saveError = true }
        }
    }

    fun dismissError() { saveError = false }
    fun discard() { player.release(); recorder.discard() }
    fun hasUnsaved(): Boolean = recorder.state.value.let { it == RecState.Recording || it == RecState.Paused || it is RecState.Stopped } && !saved

    override fun onCleared() {
        player.release()
        recorder.release()
        // An unsaved file is an orphan: it is discarded by the orphan sweep (and right here when possible).
        if (!saved) recorder.discard()
    }
}

@Composable
fun RecorderScreen(container: AppContainer, session: UnlockedSession, onClose: () -> Unit, onFinished: () -> Unit, onWriteInstead: () -> Unit) {
    val vm = sessionVm(session, key = "recorder") { RecorderViewModel(session.journal, session.audio) }
    val ctx = LocalContext.current
    val state by vm.recorder.state.collectAsState()
    val elapsed by vm.recorder.elapsedMs.collectAsState()
    val player by vm.player.state.collectAsState()
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) }
    var asked by remember { mutableStateOf(false) }
    var confirmExit by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        container.endExternalFlow(); granted = ok; asked = true
    }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.onBackgrounded() }
    BackHandler(enabled = !vm.saved) { if (vm.hasUnsaved()) confirmExit = true else onClose() }

    if (vm.saved) { SaveConfirmation(onFinished); return }

    AmbientBackground(SignatureGradient.DarkTide, strength = 0.85f) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            TopBar("Speak", { if (vm.hasUnsaved()) confirmExit = true else onClose() })
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                when {
                    !granted -> PermissionGate(
                        permanentlyDenied = asked && !androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(ctx as android.app.Activity, Manifest.permission.RECORD_AUDIO),
                        onAllow = { container.beginExternalFlow(); launcher.launch(Manifest.permission.RECORD_AUDIO) },
                        onSettings = {
                            container.beginExternalFlow()
                            ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)))
                        },
                        onWriteInstead = onWriteInstead,
                    )
                    state is RecState.Idle -> {
                        Text("Say whatever you need to.", style = MaterialTheme.typography.headlineMedium, color = U.colors.textPrimary, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(12.dp))
                        Text("Your voice is recorded and encrypted on this device only.", style = MaterialTheme.typography.bodyMedium, color = U.colors.textSecondary, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(40.dp))
                        IconButton({ vm.start() }, Modifier.size(104.dp).clip(CircleShape).background(U.colors.recording)) {
                            Icon(Icons.Rounded.Mic, "Start recording", tint = U.colors.onPrimary, modifier = Modifier.size(44.dp))
                        }
                        Spacer(Modifier.height(12.dp))
                        Text("Tap to start", style = MaterialTheme.typography.labelMedium, color = U.colors.textSecondary)
                    }
                    state is RecState.Recording || state is RecState.Paused -> RecordingView(state is RecState.Paused, elapsed, vm)
                    state is RecState.Stopped -> {
                        val s = state as RecState.Stopped
                        LaunchedEffect(s.fileId) { vm.prepareReview(s.fileId) }
                        ReviewView(vm, s, player, onSave = { vm.save() }, onDiscard = { confirmExit = true })
                    }
                    state is RecState.Failed -> {
                        Text((state as RecState.Failed).message, color = U.colors.error, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(16.dp))
                        SecondaryButton("Try again", { vm.discard() })
                    }
                }
            }
        }
    }

    if (confirmExit) {
        ConfirmDialog(
            title = "Discard this recording?", text = "It will be permanently deleted from this device.",
            confirm = "Discard", destructive = true,
            onConfirm = { confirmExit = false; vm.discard(); onClose() },
            onDismiss = { confirmExit = false }, dismissLabel = "Keep it",
        )
    }
    if (vm.saveError) {
        ConfirmDialog("Couldn’t save", "Something went wrong saving this recording. It’s still here; please try again.", "Try again", { vm.dismissError(); vm.save() }, vm::dismissError)
    }
}

@Composable
private fun PermissionGate(permanentlyDenied: Boolean, onAllow: () -> Unit, onSettings: () -> Unit, onWriteInstead: () -> Unit) {
    Text(
        if (permanentlyDenied) "Microphone access is off" else "Allow the microphone?",
        style = MaterialTheme.typography.headlineMedium, color = U.colors.textPrimary, textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(12.dp))
    Text(
        if (permanentlyDenied) "Voice entries need the microphone. You can turn it on in your phone’s settings, or write instead. Writing works without it."
        else "Unsaid uses the microphone only while you’re recording, and only to save your voice on this device, encrypted. It’s never sent anywhere.",
        style = MaterialTheme.typography.bodyMedium, color = U.colors.textSecondary, textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(28.dp))
    if (permanentlyDenied) PrimaryButton("Open settings", onSettings, Modifier.fillMaxWidth()) else PrimaryButton("Allow microphone", onAllow, Modifier.fillMaxWidth())
    Spacer(Modifier.height(8.dp))
    GhostButton("Write instead", onWriteInstead)
}

@Composable
private fun RecordingView(paused: Boolean, elapsedMs: Long, vm: RecorderViewModel) {
    val reduce = LocalReduceMotion.current
    val pulse = if (reduce || paused) 1f else rememberInfiniteTransition(label = "pulse").animateFloat(
        1f, 1.08f, androidx.compose.animation.core.infiniteRepeatable(tween(1800), RepeatMode.Reverse), label = "p",
    ).value
    val label = if (paused) "Paused" else "Recording"
    // The accessible description only changes once a second, so screen readers aren't flooded.
    val secs = elapsedMs / 1000
    Box(
        Modifier.size(140.dp).scale(pulse).clip(CircleShape).background(U.colors.recording.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) { Box(Modifier.size(96.dp).clip(CircleShape).background(U.colors.recording.copy(alpha = if (paused) 0.35f else 0.6f))) }
    Spacer(Modifier.height(24.dp))
    Text(label, style = MaterialTheme.typography.titleMedium, color = U.colors.recording)
    Text(
        DateLabels.duration(secs * 1000), style = MaterialTheme.typography.displaySmall, color = U.colors.textPrimary,
        modifier = Modifier.semantics { contentDescription = "$label, ${DateLabels.spokenDuration(secs * 1000)}" },
    )
    Spacer(Modifier.height(32.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        SecondaryButton(if (paused) "Resume" else "Pause", { if (paused) vm.recorder.resume() else vm.recorder.pause() }, icon = if (paused) Icons.Rounded.Mic else Icons.Rounded.Pause)
        PrimaryButton("Stop", { vm.stop() }, icon = Icons.Rounded.Stop)
    }
}

@Composable
private fun ReviewView(vm: RecorderViewModel, s: RecState.Stopped, player: app.unsaid.platform.PlayerState, onSave: () -> Unit, onDiscard: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Here’s what you said.", style = MaterialTheme.typography.headlineSmall, color = U.colors.textPrimary)
        if (vm.backgroundedNotice || s.interrupted) {
            Text("The recording stopped when you left. What was captured is below; you can save or discard it.", style = MaterialTheme.typography.bodyMedium, color = U.colors.textSecondary)
        }
        AudioPlayerCard(player, onPlayPause = vm::togglePlay, onSeek = vm.player::seekTo)
        UnsaidTextField(vm.title, vm::onTitle, "Title (optional)")
        MoodPicker(vm.mood, vm::onMood)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            GhostButton("Discard", onDiscard, destructive = true)
            Spacer(Modifier.weight(1f))
            PrimaryButton("Save", onSave, enabled = s.durationMs > 0)
        }
    }
}

