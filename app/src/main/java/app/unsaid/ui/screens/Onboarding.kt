package app.unsaid.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.fragment.app.FragmentActivity
import app.unsaid.AppContainer
import app.unsaid.platform.enableBiometric
import app.unsaid.security.PasscodePolicy
import app.unsaid.security.SessionKeys
import app.unsaid.ui.components.GhostButton
import app.unsaid.ui.components.PasscodeDots
import app.unsaid.ui.components.PasscodePad
import app.unsaid.ui.components.PrimaryButton
import app.unsaid.ui.theme.AmbientBackground
import app.unsaid.ui.theme.SignatureGradient
import app.unsaid.ui.theme.U
import app.unsaid.util.PasscodeBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class Page(val title: String, val body: String)

private val pages = listOf(
    Page("Unsaid", "A private place to unload your mind.\nWrite it. Say it. Leave it here."),
    Page(
        "Only on this device",
        "There’s no account and no cloud sync. Your entries and voice notes stay on this phone, encrypted, and nothing is analysed or sent anywhere.",
    ),
    Page(
        "Your passcode is the key",
        "You’ll create a passcode next. It protects everything you write here.\n\nIf you lose it, we can’t recover it, and your entries may be lost for good. That’s the price of true privacy.",
    ),
)

@Composable
fun WelcomeScreen(onContinue: () -> Unit) {
    var i by remember { mutableIntStateOf(0) }
    val last = i == pages.lastIndex
    AmbientBackground(SignatureGradient.EmeraldVeil) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(28.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Spacer(Modifier.height(48.dp))
            Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Text(pages[i].title, style = MaterialTheme.typography.displaySmall, color = U.colors.textPrimary)
                Text(pages[i].body, style = MaterialTheme.typography.bodyLarge, color = U.colors.textPrimary.copy(alpha = 0.92f))
            }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    pages.indices.forEach { p ->
                        Box(
                            Modifier.padding(4.dp).height(6.dp).width(if (p == i) 22.dp else 6.dp)
                                .background(if (p == i) U.colors.primaryGlow else U.colors.textSecondary.copy(alpha = 0.5f), androidx.compose.foundation.shape.CircleShape),
                        )
                    }
                }
                PrimaryButton(if (last) "Create my passcode" else "Continue", onClick = { if (last) onContinue() else i++ }, modifier = Modifier.fillMaxWidth())
                // Onboarding can be stepped back, but security setup itself cannot be skipped.
                if (i > 0) GhostButton("Back", { i-- }, Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }
}

private enum class Stage { ENTER, CONFIRM, BIOMETRIC }

/** Passcode creation: enter → confirm → optional biometrics. Journal screens remain unreachable throughout. */
@Composable
fun SetupFlow(container: AppContainer, activity: FragmentActivity, onKeysCreated: (SessionKeys) -> Unit, onFinished: () -> Unit) {
    var stage by remember { mutableStateOf(Stage.ENTER) }
    var custom by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var keys by remember { mutableStateOf<SessionKeys?>(null) }
    val maxLen = if (custom) PasscodePolicy.MAX_LENGTH else PasscodePolicy.DEFAULT_LENGTH
    val first = remember(custom) { PasscodeBuffer(maxLen) }
    val second = remember(custom) { PasscodeBuffer(maxLen) }
    val scope = rememberCoroutineScope()
    val bioAvailable = remember { container.biometric.isAvailable() }

    fun finish() { onFinished() }

    fun create() {
        busy = true
        scope.launch {
            val k = withContext(Dispatchers.Default) { container.prepareFreshSetup(); container.auth.setup(first.toCharArray()) }
            first.clear(); second.clear()
            keys = k
            container.isSetUp.value = true
            onKeysCreated(k)
            busy = false
            if (bioAvailable) stage = Stage.BIOMETRIC else finish()
        }
    }

    fun submitFirst() {
        val problem = PasscodePolicy.validate(first.toCharArray())
        if (problem != null) { error = PasscodePolicy.message(problem); first.clear(); return }
        error = null; stage = Stage.CONFIRM
    }

    fun submitSecond() {
        if (first.toCharArray().contentEquals(second.toCharArray())) create()
        else { error = "Those didn’t match. Let’s try again."; second.clear(); first.clear(); stage = Stage.ENTER }
    }

    AmbientBackground(SignatureGradient.EmeraldVeil, strength = 0.8f) {
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 24.dp, vertical = 16.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(24.dp))
            Icon(if (stage == Stage.BIOMETRIC) Icons.Rounded.Fingerprint else Icons.Rounded.Lock, null, tint = U.colors.primaryGlow)
            Spacer(Modifier.height(16.dp))
            if (stage == Stage.BIOMETRIC) {
                Text("Unlock with biometrics?", style = MaterialTheme.typography.headlineMedium, color = U.colors.textPrimary, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Text(
                    "You can use your fingerprint or face instead of typing your passcode. Your passcode will always still work.",
                    style = MaterialTheme.typography.bodyLarge, color = U.colors.textSecondary, textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(32.dp))
                PrimaryButton("Turn on biometrics", {
                    container.beginExternalFlow()
                    keys?.let { k ->
                        enableBiometric(activity, container, k) { ok -> if (ok) container.settings.update { it.copy(biometricEnabled = true) }; finish() }
                    } ?: finish()
                }, Modifier.fillMaxWidth())
                GhostButton("Not now", { finish() })
            } else {
                val title = if (stage == Stage.ENTER) "Create your passcode" else "Confirm your passcode"
                Text(title, style = MaterialTheme.typography.headlineMedium, color = U.colors.textPrimary, textAlign = TextAlign.Center, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                Spacer(Modifier.height(8.dp))
                Text(
                    if (stage == Stage.ENTER) "Choose ${if (custom) "4 to 12" else "6"} digits you’ll remember. We can’t reset it for you."
                    else "Enter it once more.",
                    style = MaterialTheme.typography.bodyMedium, color = U.colors.textSecondary, textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(28.dp))
                val buf = if (stage == Stage.ENTER) first else second
                PasscodeDots(buf.length, if (custom) maxOf(buf.length, PasscodePolicy.MIN_LENGTH) else maxLen, error != null)
                Box(Modifier.height(44.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    error?.let {
                        Text(it, color = U.colors.error, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive })
                    }
                }
                PasscodePad(
                    onDigit = { c ->
                        if (busy) return@PasscodePad
                        error = null
                        buf.append(c)
                        if (!custom && buf.length == maxLen) { if (stage == Stage.ENTER) submitFirst() else submitSecond() }
                    },
                    onBackspace = { if (!busy) buf.backspace() },
                    enabled = !busy,
                )
                Spacer(Modifier.height(16.dp))
                if (custom) {
                    PrimaryButton(
                        "Continue", { if (stage == Stage.ENTER) submitFirst() else submitSecond() },
                        Modifier.fillMaxWidth(), enabled = !busy && buf.length >= PasscodePolicy.MIN_LENGTH,
                    )
                }
                if (stage == Stage.ENTER) {
                    GhostButton(if (custom) "Use a 6-digit passcode" else "Choose a different length (4–12 digits)", {
                        custom = !custom; error = null
                    })
                }
            }
        }
    }
}
