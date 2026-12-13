package app.unsaid.ui.screens

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import app.unsaid.AppContainer
import app.unsaid.security.UnlockResult
import app.unsaid.ui.components.ConfirmDialog
import app.unsaid.ui.components.GhostButton
import app.unsaid.ui.components.PasscodeDots
import app.unsaid.ui.components.PasscodePad
import app.unsaid.ui.components.UnsaidTextField
import app.unsaid.ui.theme.AmbientBackground
import app.unsaid.ui.theme.LocalReduceMotion
import app.unsaid.ui.theme.SignatureGradient
import app.unsaid.ui.theme.U
import app.unsaid.util.PasscodeBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Shows no journal content of any kind. A wrong passcode says only that it wasn't right; it never reveals
 * whether entries exist.
 */
@Composable
fun LockScreen(container: AppContainer, activity: FragmentActivity) {
    val settings by container.settings.state.collectAsState()
    val len = remember { container.auth.passcodeLength() }
    val buf = remember { PasscodeBuffer(len) }
    var message by remember { mutableStateOf<String?>(null) }
    var wrong by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var lockedUntil by remember { mutableLongStateOf(SystemClock.elapsedRealtime() + container.auth.throttleRemainingMs()) }
    var remaining by remember { mutableLongStateOf(container.auth.throttleRemainingMs()) }
    var showForgot by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val reduce = LocalReduceMotion.current
    val bioReady = settings.biometricEnabled && container.biometric.isAvailable() && container.auth.isBiometricEnrolled()

    // fade in from black: the lock transition darkens into a neutral secure state
    val alpha by animateFloatAsState(1f, tween(if (reduce) 0 else 450), label = "lockFade")

    LaunchedEffect(lockedUntil) {
        while (true) {
            remaining = (lockedUntil - SystemClock.elapsedRealtime()).coerceAtLeast(0)
            if (remaining == 0L) break
            delay(250)
        }
    }

    fun tryBiometric() {
        val blob = container.auth.metadata()?.biometric ?: return
        val cipher = container.biometric.unlockCipher(blob)
        if (cipher == null) {
            // key invalidated (e.g. new fingerprint enrolled): fall back to passcode, never lock the user out
            container.auth.saveBiometric(null); container.settings.update { it.copy(biometricEnabled = false) }
            message = "Biometrics changed. Please use your passcode."
            return
        }
        container.beginExternalFlow()
        container.biometric.prompt(
            activity, "Unlock Unsaid", null, cipher,
            onSuccess = { c ->
                val master = runCatching { container.biometric.open(c, blob) }.getOrNull()
                if (master == null) { message = "Please use your passcode."; return@prompt }
                val r = container.auth.unlockWithBiometricKey(master)
                master.fill(0)
                if (r is UnlockResult.Success) container.onUnlocked(r.keys)
            },
            onFailure = { },
        )
    }

    LaunchedEffect(Unit) { if (bioReady) tryBiometric() }

    fun attempt() {
        busy = true
        val code = buf.toCharArray()
        scope.launch {
            val r = withContext(Dispatchers.Default) { container.auth.unlock(code) }
            code.fill('0'); buf.clear(); busy = false
            when (r) {
                is UnlockResult.Success -> container.onUnlocked(r.keys)
                is UnlockResult.Wrong -> {
                    wrong = true
                    message = "That wasn’t right."
                    if (r.lockedForMs > 0) lockedUntil = SystemClock.elapsedRealtime() + r.lockedForMs
                }
                is UnlockResult.Throttled -> { lockedUntil = SystemClock.elapsedRealtime() + r.remainingMs }
                UnlockResult.Unrecoverable -> message = "Something went wrong unlocking. Please try again."
            }
        }
    }

    val locked = remaining > 0
    AmbientBackground(SignatureGradient.EmeraldVeil, strength = 0.7f, modifier = Modifier.graphicsLayer { this.alpha = alpha }) {
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 24.dp, vertical = 16.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(40.dp))
            Text("Unsaid", style = MaterialTheme.typography.displaySmall, color = U.colors.textPrimary)
            Spacer(Modifier.height(8.dp))
            Text("Your space is private.", style = MaterialTheme.typography.bodyLarge, color = U.colors.textSecondary)
            Spacer(Modifier.height(36.dp))
            PasscodeDots(buf.length, len, wrong)
            Box(Modifier.height(56.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val text = when {
                    locked -> "Too many tries. You can try again in ${formatWait(remaining)}."
                    else -> message
                }
                if (text != null) {
                    Text(
                        text, color = if (locked || wrong) U.colors.error else U.colors.textSecondary, style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
            PasscodePad(
                onDigit = { c ->
                    if (busy || locked) return@PasscodePad
                    wrong = false; message = null
                    buf.append(c)
                    if (buf.length == len) attempt()
                },
                onBackspace = { if (!busy) { buf.backspace(); wrong = false } },
                enabled = !busy && !locked,
                extraKey = {
                    if (bioReady) IconButton({ tryBiometric() }, Modifier.size(72.dp)) {
                        Icon(Icons.Rounded.Fingerprint, "Unlock with biometrics", tint = U.colors.primaryGlow, modifier = Modifier.size(32.dp))
                    }
                },
            )
            Spacer(Modifier.height(20.dp))
            GhostButton("Can’t remember your passcode?", { showForgot = true })
        }
    }

    if (showForgot) ForgotDialog(container, onDismiss = { showForgot = false })
}

private fun formatWait(ms: Long): String {
    val s = (ms + 999) / 1000
    return if (s >= 60) "${s / 60} min ${s % 60} sec" else "$s sec"
}

@Composable
private fun ForgotDialog(container: AppContainer, onDismiss: () -> Unit) {
    var phrase by remember { mutableStateOf("") }
    ConfirmDialog(
        title = "Start over?",
        text = "There’s no way to recover a lost passcode. Your entries are encrypted with it, so no one, including us, can open them without it.\n\nIf you can’t remember it, the only option is to erase everything on this device and start fresh. This can’t be undone.",
        confirm = "Erase everything", destructive = true, confirmEnabled = phrase.trim().equals("ERASE", ignoreCase = false),
        onConfirm = { onDismiss(); container.fullReset() }, onDismiss = onDismiss, dismissLabel = "Keep trying",
        extra = { UnsaidTextField(phrase, { phrase = it }, "Type ERASE to confirm") },
    )
}
