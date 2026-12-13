package app.unsaid.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.unsaid.ui.components.TopBar
import app.unsaid.ui.theme.U

private val sections = listOf(
    "No account" to "Unsaid doesn’t ask you to sign up or sign in. There’s no profile and nobody to share with.",
    "Stays on this device" to "Your entries and voice recordings are stored only on this phone. There’s no cloud sync, no analysis, and no AI. Unsaid doesn’t use the internet at all.",
    "Encrypted at rest" to "Everything you save is encrypted on the device with a key that’s protected by your passcode and your phone’s secure hardware where available. Audio is encrypted as it’s recorded, so it’s never stored unprotected.",
    "Your passcode" to "If you forget your passcode, we can’t recover it, and without it your entries may be lost for good. You can change it any time in Settings.",
    "Backups" to "Unsaid is excluded from your phone’s automatic backups. If you want a copy, use Export in Settings. The archive you create is encrypted with its own password; once it leaves the app, keep it somewhere you trust.",
    "Limits you should know about" to "No app can promise perfect safety. A phone that is rooted or infected with malware, someone who knows your passcode or uses your phone while it’s unlocked, and exports copied to untrusted places can all expose what you’ve written. Screenshot blocking works on most, but not every, device. Deleting can’t guarantee that flash storage is physically overwritten, which is why your content is also protected by encryption whose key is destroyed on delete.",
    "Permissions" to "The microphone is requested only when you choose to record, and only used while you’re recording. Choosing a file to export or import uses your phone’s file picker, so Unsaid never needs broad access to your storage.",
)

@Composable
fun PrivacyScreen(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        TopBar("Privacy & about", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Text("Your mind is yours. Your words are yours. Your space is yours.", style = MaterialTheme.typography.titleLarge, color = U.colors.primaryGlow)
            sections.forEach { (t, b) ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(t, style = MaterialTheme.typography.titleMedium, color = U.colors.textPrimary)
                    Text(b, style = MaterialTheme.typography.bodyMedium, color = U.colors.textSecondary)
                }
            }
            Text("Unsaid is a place to express yourself. It isn’t therapy or medical advice. If you’re struggling, reaching out to someone you trust or a local support service can help.", style = MaterialTheme.typography.bodySmall, color = U.colors.textSecondary)
            Text("Version 1.0.0", style = MaterialTheme.typography.bodySmall, color = U.colors.textSecondary)
        }
    }
}
