package app.unsaid.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.unsaid.AppContainer
import app.unsaid.security.PasscodePolicy
import app.unsaid.security.UnlockResult
import app.unsaid.ui.components.GhostButton
import app.unsaid.ui.components.PasscodeDots
import app.unsaid.ui.components.PasscodePad
import app.unsaid.ui.components.PrimaryButton
import app.unsaid.ui.components.TopBar
import app.unsaid.ui.theme.U
import app.unsaid.util.PasscodeBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class CStage { CURRENT, NEW, CONFIRM, DONE }

/** Verifies the current passcode, then re-wraps the same master key: no entry or audio is re-encrypted or lost. */
@Composable
fun ChangePasscodeScreen(container: AppContainer, onBack: () -> Unit) {
    var stage by remember { mutableStateOf(CStage.CURRENT) }
    var custom by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val curLen = remember { container.auth.passcodeLength() }
    val newMax = if (custom) PasscodePolicy.MAX_LENGTH else PasscodePolicy.DEFAULT_LENGTH
    val current = remember { PasscodeBuffer(curLen) }
    val first = remember(custom) { PasscodeBuffer(newMax) }
    val second = remember(custom) { PasscodeBuffer(newMax) }
    val scope = rememberCoroutineScope()

    fun commit() {
        busy = true
        scope.launch {
            val r = withContext(Dispatchers.Default) { container.auth.changePasscode(current.toCharArray(), first.toCharArray()) }
            busy = false
            when (r) {
                is UnlockResult.Success -> { r.keys.close(); stage = CStage.DONE; error = null }
                is UnlockResult.Wrong -> { error = "Your current passcode wasn’t right."; stage = CStage.CURRENT }
                is UnlockResult.Throttled -> { error = "Too many tries. Please wait a little."; stage = CStage.CURRENT }
                UnlockResult.Unrecoverable -> { error = "Couldn’t change your passcode. Please try again."; stage = CStage.CURRENT }
            }
            current.clear(); first.clear(); second.clear()
        }
    }

    fun submitNew() {
        val p = PasscodePolicy.validate(first.toCharArray())
        if (p != null) { error = PasscodePolicy.message(p); first.clear(); return }
        error = null; stage = CStage.CONFIRM
    }

    fun submitConfirm() {
        if (first.toCharArray().contentEquals(second.toCharArray())) commit()
        else { error = "Those didn’t match. Let’s try again."; first.clear(); second.clear(); stage = CStage.NEW }
    }

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        TopBar("Change passcode", onBack)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (stage == CStage.DONE) {
                Spacer(Modifier.height(48.dp))
                Text("Passcode changed", style = MaterialTheme.typography.headlineMedium, color = U.colors.textPrimary)
                Spacer(Modifier.height(12.dp))
                Text("Use your new passcode next time. Your entries are all still here.", color = U.colors.textSecondary, textAlign = TextAlign.Center)
                Spacer(Modifier.height(32.dp))
                PrimaryButton("Done", onBack, Modifier.fillMaxWidth())
                return@Column
            }
            val title = when (stage) { CStage.CURRENT -> "Enter your current passcode"; CStage.NEW -> "Choose a new passcode"; else -> "Confirm your new passcode" }
            Text(title, style = MaterialTheme.typography.headlineSmall, color = U.colors.textPrimary, textAlign = TextAlign.Center, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Spacer(Modifier.height(24.dp))
            val buf = when (stage) { CStage.CURRENT -> current; CStage.NEW -> first; else -> second }
            PasscodeDots(buf.length, if (stage == CStage.CURRENT) curLen else if (custom) maxOf(buf.length, 4) else newMax, error != null)
            Box(Modifier.height(48.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
                error?.let { Text(it, color = U.colors.error, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive }) }
            }
            PasscodePad(
                onDigit = { c ->
                    if (busy) return@PasscodePad
                    error = null
                    buf.append(c)
                    when {
                        stage == CStage.CURRENT && buf.length == curLen -> stage = CStage.NEW
                        stage == CStage.NEW && !custom && buf.length == newMax -> submitNew()
                        stage == CStage.CONFIRM && !custom && buf.length == newMax -> submitConfirm()
                    }
                },
                onBackspace = { if (!busy) buf.backspace() }, enabled = !busy,
            )
            Spacer(Modifier.height(12.dp))
            if (custom && stage != CStage.CURRENT) {
                PrimaryButton("Continue", { if (stage == CStage.NEW) submitNew() else submitConfirm() }, Modifier.fillMaxWidth(), enabled = !busy && buf.length >= 4)
            }
            if (stage == CStage.NEW) GhostButton(if (custom) "Use a 6-digit passcode" else "Choose a different length (4–12 digits)", { custom = !custom; first.clear(); error = null })
        }
    }
}
