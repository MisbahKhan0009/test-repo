package app.unsaid.snapshots

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.unsaid.data.db.EntrySummary
import app.unsaid.platform.PlayerState
import app.unsaid.ui.components.*
import app.unsaid.ui.screens.WelcomeScreen
import app.unsaid.ui.theme.*
import org.junit.Rule
import org.junit.Test

/** Renders key surfaces on the JVM so the Nocturne look can be inspected without a device. */
class GalleryTest {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5, showSystemUi = false)

    private fun shot(name: String, content: @Composable () -> Unit) =
        paparazzi.snapshot(name) { UnsaidTheme(reduceMotion = true) { content() } }

    @Test fun welcome() = shot("welcome") { WelcomeScreen({}) }

    @Test fun gradients() = shot("gradients") {
        Column(Modifier.fillMaxSize()) {
            SignatureGradient.values().forEach { g ->
                AmbientBackground(g, Modifier.weight(1f)) {
                    Text(g.name, style = MaterialTheme.typography.headlineMedium, color = U.colors.textPrimary, modifier = Modifier.padding(20.dp))
                }
            }
        }
    }

    @Test fun homeLike() = shot("home_like") {
        AmbientBackground(SignatureGradient.DeepCanopy) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Spacer(Modifier.height(80.dp))
                Text("What’s weighing on you?", style = MaterialTheme.typography.displaySmall, color = U.colors.textPrimary)
                Spacer(Modifier.height(16.dp))
                PrimaryButton("Let it out", {}, Modifier.fillMaxWidth())
                SecondaryButton("Write", {}, Modifier.fillMaxWidth())
                Spacer(Modifier.height(24.dp))
                EntryRow(EntrySummary("1", "TEXT", "Tuesday", "A heavy day but I said it out loud, and that helped a little.", 1, 1, "SAD", null, null), {})
                EntryRow(EntrySummary("2", "AUDIO", null, null, 1, 1, "CALM", 65_000, null), {})
                EntryRow(EntrySummary("3", "UNSENT_LETTER", null, "Dear Sam, there are things I never said", 1, 1, null, null, "Sam"), {})
            }
        }
    }

    @Test fun lockLike() = shot("lock_like") {
        AmbientBackground(SignatureGradient.EmeraldVeil, strength = 0.7f) {
            Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                Spacer(Modifier.height(60.dp))
                Text("Unsaid", style = MaterialTheme.typography.displaySmall, color = U.colors.textPrimary)
                Text("Your space is private.", color = U.colors.textSecondary)
                Spacer(Modifier.height(32.dp))
                PasscodeDots(3, 6)
                Spacer(Modifier.height(40.dp))
                PasscodePad({}, {})
            }
        }
    }

    @Test fun recorderAndPlayer() = shot("recorder_like") {
        AmbientBackground(SignatureGradient.DarkTide, strength = 0.85f) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Spacer(Modifier.height(60.dp))
                Text("Here’s what you said.", style = MaterialTheme.typography.headlineSmall, color = U.colors.textPrimary)
                AudioPlayerCard(PlayerState(durationMs = 65_000, positionMs = 21_000), {}, {})
                MoodPicker(app.unsaid.data.Mood.CALM, {})
                UnsaidTextField("Morning thoughts", {}, "Title (optional)")
            }
        }
    }
}
