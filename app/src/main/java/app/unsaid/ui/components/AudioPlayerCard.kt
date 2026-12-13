package app.unsaid.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.unsaid.platform.PlayerState
import app.unsaid.ui.theme.U
import app.unsaid.util.DateLabels

/** Play/pause + seek + duration. Never autoplays. */
@Composable
fun AudioPlayerCard(state: PlayerState, onPlayPause: () -> Unit, onSeek: (Long) -> Unit, modifier: Modifier = Modifier) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val dur = state.durationMs.coerceAtLeast(1)
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            if (state.error) {
                Text("This recording can’t be played right now.", color = U.colors.error, style = MaterialTheme.typography.bodyMedium)
                return@Column
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onPlayPause,
                    Modifier.size(56.dp).clip(CircleShape).background(U.colors.primary),
                ) {
                    Icon(
                        if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (state.isPlaying) "Pause" else "Play", tint = U.colors.onPrimary, modifier = Modifier.size(30.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Slider(
                        value = dragging ?: (state.positionMs.toFloat() / dur),
                        onValueChange = { dragging = it },
                        onValueChangeFinished = { dragging?.let { onSeek((it * dur).toLong()) }; dragging = null },
                        colors = SliderDefaults.colors(
                            thumbColor = U.colors.primaryGlow, activeTrackColor = U.colors.primary, inactiveTrackColor = U.colors.surfaceVariant,
                        ),
                        modifier = Modifier.semantics {
                            contentDescription = "Playback position ${DateLabels.spokenDuration(state.positionMs)} of ${DateLabels.spokenDuration(state.durationMs)}"
                        },
                    )
                    Row(Modifier.fillMaxWidth()) {
                        Text(DateLabels.duration(((dragging ?: 0f) * dur).toLong().takeIf { dragging != null } ?: state.positionMs), style = MaterialTheme.typography.labelMedium, color = U.colors.textSecondary, modifier = Modifier.weight(1f))
                        Text(DateLabels.duration(state.durationMs), style = MaterialTheme.typography.labelMedium, color = U.colors.textSecondary)
                    }
                }
            }
        }
    }
}
