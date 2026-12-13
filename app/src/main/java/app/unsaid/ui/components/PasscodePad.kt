package app.unsaid.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.unsaid.ui.theme.U

/** Progress dots. Announces only the count entered, never the digits. */
@Composable
fun PasscodeDots(filled: Int, total: Int, error: Boolean = false, modifier: Modifier = Modifier) {
    Row(
        modifier.semantics { contentDescription = "$filled of $total digits entered" },
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(total) { i ->
            val on = i < filled
            Box(
                Modifier.size(14.dp).clip(CircleShape)
                    .background(if (on) (if (error) U.colors.error else U.colors.primaryGlow) else androidx.compose.ui.graphics.Color.Transparent)
                    .border(1.5.dp, if (error) U.colors.error else if (on) U.colors.primaryGlow else U.colors.textSecondary, CircleShape),
            )
        }
    }
}

/** In-app numeric keypad: keeps the passcode out of the system keyboard (suggestions, learning, clipboard). */
@Composable
fun PasscodePad(onDigit: (Char) -> Unit, onBackspace: () -> Unit, enabled: Boolean = true, modifier: Modifier = Modifier, extraKey: @Composable () -> Unit = { Spacer(Modifier.size(72.dp)) }) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        listOf("123", "456", "789").forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) { row.forEach { Key(it, enabled) { onDigit(it) } } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) { extraKey() }
            Key('0', enabled) { onDigit('0') }
            Box(
                Modifier.size(72.dp).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClickLabel = "Delete last digit") { onBackspace() }
                    .semantics { contentDescription = "Delete last digit" },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Rounded.Backspace, null, tint = U.colors.textSecondary) }
        }
    }
}

@Composable
private fun Key(c: Char, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(72.dp).clip(CircleShape).background(U.colors.surface.copy(alpha = if (enabled) 0.85f else 0.4f))
            .border(1.dp, U.colors.border, CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = c.toString() },
        contentAlignment = Alignment.Center,
    ) {
        Text(c.toString(), style = MaterialTheme.typography.headlineSmall, color = if (enabled) U.colors.textPrimary else U.colors.textSecondary)
    }
}

