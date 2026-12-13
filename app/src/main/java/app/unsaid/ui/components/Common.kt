package app.unsaid.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Mail
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.unsaid.data.EntryType
import app.unsaid.data.Mood
import app.unsaid.data.db.EntrySummary
import app.unsaid.ui.theme.U
import app.unsaid.util.DateLabels

@Composable
fun TopBar(title: String, onBack: (() -> Unit)?, modifier: Modifier = Modifier, actions: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            IconButton(onBack, Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = U.colors.textPrimary)
            }
        } else Spacer(Modifier.width(16.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, color = U.colors.textPrimary, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier.clip(shape).background(U.colors.surface).border(1.dp, U.colors.border, shape).then(
            if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier,
        ),
    ) { content() }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = U.colors.textSecondary, modifier = modifier.padding(horizontal = 4.dp, vertical = 6.dp))
}

fun EntryType.icon(): ImageVector = when (this) {
    EntryType.TEXT -> Icons.Rounded.Notes
    EntryType.AUDIO -> Icons.Rounded.GraphicEq
    EntryType.UNSENT_LETTER -> Icons.Rounded.Mail
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MoodPicker(selected: Mood?, onSelect: (Mood?) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        SectionLabel("How does it feel? (optional)")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            MoodChip("No mood", selected == null) { onSelect(null) }
            Mood.values().forEach { m -> MoodChip(m.label, selected == m) { onSelect(if (selected == m) null else m) } }
        }
    }
}

@Composable
fun MoodChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected, onClick = onClick, label = { Text(label) },
        leadingIcon = if (selected) ({ Icon(Icons.Rounded.Check, null, Modifier.size(18.dp)) }) else null,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = U.colors.surface, labelColor = U.colors.textSecondary,
            selectedContainerColor = U.colors.surfaceVariant, selectedLabelColor = U.colors.textPrimary,
            selectedLeadingIconColor = U.colors.primaryGlow,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true, selected = selected, borderColor = U.colors.border, selectedBorderColor = U.colors.primary,
        ),
        modifier = Modifier.height(48.dp),
    )
}

@Composable
fun EntryRow(e: EntrySummary, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val type = EntryType.valueOf(e.type)
    val title = e.title?.takeIf { it.isNotBlank() } ?: when (type) {
        EntryType.AUDIO -> "Voice entry"
        EntryType.UNSENT_LETTER -> "Unsent letter" + (e.recipientLabel?.let { " to $it" } ?: "")
        else -> "Untitled entry"
    }
    val mood = Mood.fromName(e.mood)?.label
    val desc = buildString {
        append(type.label).append(". ").append(title).append(". ").append(DateLabels.full(e.updatedAt))
        if (mood != null) append(". Mood: $mood")
    }
    Card(modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = desc }, onClick) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(U.colors.surfaceVariant), contentAlignment = Alignment.Center) {
                Icon(type.icon(), null, tint = U.colors.primaryGlow, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = U.colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val preview = if (type == EntryType.AUDIO) "Voice · ${DateLabels.duration(e.audioDurationMs ?: 0)}" else e.snippet?.replace('\n', ' ')
                if (!preview.isNullOrBlank()) {
                    Text(preview, style = MaterialTheme.typography.bodyMedium, color = U.colors.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(DateLabels.time(e.updatedAt), style = MaterialTheme.typography.labelMedium, color = U.colors.textSecondary)
                    if (mood != null) Text("· $mood", style = MaterialTheme.typography.labelMedium, color = U.colors.textSecondary)
                }
            }
        }
    }
}

@Composable
fun ConfirmDialog(
    title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit,
    destructive: Boolean = false, dismissLabel: String = "Cancel", confirmEnabled: Boolean = true,
    extra: @Composable () -> Unit = {},
) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = U.colors.surface, titleContentColor = U.colors.textPrimary, textContentColor = U.colors.textSecondary,
        title = { Text(title) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Text(text); extra() } },
        confirmButton = { GhostButton(confirm, onConfirm, destructive = destructive, enabled = confirmEnabled) },
        dismissButton = { GhostButton(dismissLabel, onDismiss) },
        shape = RoundedCornerShape(24.dp),
        properties = androidx.compose.ui.window.DialogProperties(securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn),
    )
}

@Composable
fun UnsaidTextField(
    value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier = Modifier,
    singleLine: Boolean = true, minLines: Int = 1, keyboardOptions: androidx.compose.foundation.text.KeyboardOptions = androidx.compose.foundation.text.KeyboardOptions.Default,
    visualTransformation: androidx.compose.ui.text.input.VisualTransformation = androidx.compose.ui.text.input.VisualTransformation.None,
    isError: Boolean = false, supporting: String? = null,
) {
    OutlinedTextField(
        value, onValueChange, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = singleLine, minLines = minLines,
        keyboardOptions = keyboardOptions, visualTransformation = visualTransformation, isError = isError,
        supportingText = supporting?.let { { Text(it) } },
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = U.colors.primary, unfocusedBorderColor = U.colors.border,
            focusedLabelColor = U.colors.primaryGlow, unfocusedLabelColor = U.colors.textSecondary,
            focusedTextColor = U.colors.textPrimary, unfocusedTextColor = U.colors.textPrimary, cursorColor = U.colors.primaryGlow,
            errorBorderColor = U.colors.error, errorLabelColor = U.colors.error, errorSupportingTextColor = U.colors.error,
        ),
    )
}

@Composable
fun GentleMessage(title: String, body: String? = null, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = U.colors.textPrimary, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (body != null) Text(body, style = MaterialTheme.typography.bodyMedium, color = U.colors.textSecondary, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        action()
    }
}
