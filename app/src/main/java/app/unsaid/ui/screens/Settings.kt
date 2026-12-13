package app.unsaid.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import app.unsaid.platform.Reminders
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import app.unsaid.AppContainer
import app.unsaid.UnlockedSession
import app.unsaid.data.ThemeChoice
import app.unsaid.platform.enableBiometric
import app.unsaid.security.AutoLockPolicy
import app.unsaid.security.UnlockResult
import app.unsaid.ui.components.Card
import app.unsaid.ui.components.ConfirmDialog
import app.unsaid.ui.components.MoodChip
import app.unsaid.ui.components.PrimaryButton
import app.unsaid.ui.components.SectionLabel
import app.unsaid.ui.components.TopBar
import app.unsaid.ui.components.UnsaidTextField
import app.unsaid.ui.theme.U
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    container: AppContainer, session: UnlockedSession, activity: FragmentActivity,
    onBack: () -> Unit, onPasscode: () -> Unit, onTransfer: () -> Unit, onPrivacy: () -> Unit,
) {
    val s by container.settings.state.collectAsState()
    val scope = rememberCoroutineScope()
    var autoLockDialog by remember { mutableStateOf(false) }
    var deleteAll by remember { mutableStateOf(false) }
    var reset by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    val bioAvailable = remember { container.biometric.isAvailable() }
    val ctx = LocalContext.current
    var timeDialog by remember { mutableStateOf(false) }
    fun enableReminders(on: Boolean) {
        container.settings.update { it.copy(remindersEnabled = on) }
        val cur = container.settings.state.value
        if (on) Reminders.schedule(ctx, cur.reminderHour, cur.reminderMinute) else Reminders.cancel(ctx)
    }
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        container.endExternalFlow()
        if (ok) enableReminders(true) else note = "Reminders need notification permission. Everything else works without it."
    }

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        TopBar("Settings", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PrimaryButton("Lock now", { container.lock() }, Modifier.fillMaxWidth())
            note?.let { Text(it, color = U.colors.primaryGlow, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(4.dp)) }

            SectionLabel("Privacy & lock")
            Card(Modifier.fillMaxWidth()) {
                Column {
                    Row2("Change passcode", "Your entries stay readable", onClick = onPasscode)
                    Row2("Auto-lock", s.autoLock.label, onClick = { autoLockDialog = true })
                    SwitchRow(
                        "Biometric unlock",
                        if (bioAvailable) "Use fingerprint or face. Your passcode always works." else "Not available on this device",
                        s.biometricEnabled, enabled = bioAvailable,
                    ) { on ->
                        if (on) {
                            container.beginExternalFlow()
                            enableBiometric(activity, container, session.keys) { ok -> container.endExternalFlow(); if (ok) container.settings.update { it.copy(biometricEnabled = true) } else note = "Biometric unlock wasn’t turned on." }
                        } else {
                            container.auth.saveBiometric(null); container.biometric.deleteKey()
                            container.settings.update { it.copy(biometricEnabled = false) }
                        }
                    }
                }
            }

            SectionLabel("Appearance")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Theme", style = MaterialTheme.typography.titleMedium, color = U.colors.textPrimary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeChoice.values().forEach { t -> MoodChip(t.label, s.theme == t) { container.settings.update { it.copy(theme = t) } } }
                    }
                }
                Column {
                    Spacer(Modifier.heightIn(min = 84.dp))
                    SwitchRow("Reduce motion", "Calm the background and animations", s.reduceMotion) { on -> container.settings.update { it.copy(reduceMotion = on) } }
                }
            }

            SectionLabel("Reminders")
            Card(Modifier.fillMaxWidth()) {
                Column {
                    SwitchRow("Daily reminder", if (s.remindersEnabled) "A quiet nudge at ${"%02d:%02d".format(s.reminderHour, s.reminderMinute)}. It never shows what you wrote." else "Off. You can turn on a gentle reminder.", s.remindersEnabled) { on ->
                        if (on) {
                            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                                container.beginExternalFlow(); notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else enableReminders(true)
                        } else enableReminders(false)
                    }
                    if (s.remindersEnabled) Row2("Reminder time", "%02d:%02d".format(s.reminderHour, s.reminderMinute), onClick = { timeDialog = true })
                }
            }

            SectionLabel("Your data")
            Card(Modifier.fillMaxWidth()) {
                Column {
                    Row2("Export or import", "Encrypted archive you control", onClick = onTransfer)
                    Row2("Delete all journal data", "Removes every entry, recording and draft", destructive = true, onClick = { deleteAll = true })
                    Row2("Reset app completely", "Also removes your passcode and settings", destructive = true, onClick = { reset = true })
                }
            }

            SectionLabel("About")
            Card(Modifier.fillMaxWidth()) { Row2("Privacy & about", "How Unsaid protects your space", onClick = onPrivacy) }
            Spacer(Modifier.heightIn(min = 24.dp))
        }
    }

    if (timeDialog) {
        val st = rememberTimePickerState(s.reminderHour, s.reminderMinute, true)
        ConfirmDialog(
            "Reminder time", "Choose when you’d like a gentle nudge.", "Set",
            onConfirm = {
                container.settings.update { it.copy(reminderHour = st.hour, reminderMinute = st.minute) }
                Reminders.schedule(ctx, st.hour, st.minute); timeDialog = false
            },
            onDismiss = { timeDialog = false },
            extra = {
                TimePicker(st, colors = TimePickerDefaults.colors(
                    clockDialColor = U.colors.surfaceVariant, selectorColor = U.colors.primary, clockDialSelectedContentColor = U.colors.onPrimary,
                    clockDialUnselectedContentColor = U.colors.textPrimary, timeSelectorSelectedContainerColor = U.colors.surfaceVariant,
                    timeSelectorUnselectedContainerColor = U.colors.background, timeSelectorSelectedContentColor = U.colors.primaryGlow,
                    timeSelectorUnselectedContentColor = U.colors.textSecondary,
                ))
            },
        )
    }

    if (autoLockDialog) {
        ConfirmDialog(
            "Auto-lock", "Lock the app when you leave it:", "Done", onConfirm = { autoLockDialog = false }, onDismiss = { autoLockDialog = false }, dismissLabel = "Close",
            extra = {
                Column {
                    AutoLockPolicy.values().forEach { p ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.RadioButton) { container.settings.update { it.copy(autoLock = p) } },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(s.autoLock == p, null, colors = RadioButtonDefaults.colors(selectedColor = U.colors.primary, unselectedColor = U.colors.textSecondary))
                            Text(p.label, Modifier.padding(start = 12.dp), color = U.colors.textPrimary)
                        }
                    }
                }
            },
        )
    }

    if (deleteAll) {
        var phrase by remember { mutableStateOf("") }
        var code by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }
        var busy by remember { mutableStateOf(false) }
        ConfirmDialog(
            "Delete all journal data?",
            "Every entry, recording and draft will be permanently erased, and the encryption key is replaced so nothing left behind can be read. Your passcode and settings stay. This can’t be undone.",
            "Delete everything", destructive = true,
            confirmEnabled = !busy && phrase == "DELETE" && code.length >= 4,
            onConfirm = {
                busy = true
                scope.launch {
                    val c = code.toCharArray()
                    val r = container.deleteAllJournalData(c)
                    c.fill('0')
                    busy = false
                    when (r) {
                        is UnlockResult.Success -> { deleteAll = false; note = "All journal data was deleted." }
                        is UnlockResult.Wrong -> err = "That passcode wasn’t right."
                        is UnlockResult.Throttled -> err = "Too many tries. Please wait a little."
                        UnlockResult.Unrecoverable -> err = "Couldn’t complete. Please try again."
                    }
                }
            },
            onDismiss = { if (!busy) deleteAll = false },
            extra = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    UnsaidTextField(phrase, { phrase = it }, "Type DELETE to confirm")
                    UnsaidTextField(
                        code, { code = it.filter(Char::isDigit).take(12) }, "Your passcode", keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        visualTransformation = PasswordVisualTransformation(), isError = err != null, supporting = err,
                    )
                }
            },
        )
    }

    if (reset) {
        var phrase by remember { mutableStateOf("") }
        ConfirmDialog(
            "Reset Unsaid completely?",
            "This erases all journal data, your passcode, biometric setup and settings. Unsaid returns to how it was on first launch. Nothing can be recovered afterwards.",
            "Reset everything", destructive = true, confirmEnabled = phrase == "RESET",
            onConfirm = { reset = false; container.fullReset() }, onDismiss = { reset = false },
            extra = { UnsaidTextField(phrase, { phrase = it }, "Type RESET to confirm") },
        )
    }
}

@Composable
private fun Row2(title: String, subtitle: String, destructive: Boolean = false, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.Center) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = if (destructive) U.colors.error else U.colors.textPrimary)
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = U.colors.textSecondary)
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 8.dp)
            .clickable(enabled = enabled, role = Role.Switch) { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = U.colors.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = U.colors.textSecondary)
        }
        Switch(
            checked, null, enabled = enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = U.colors.primary, checkedThumbColor = U.colors.onPrimary, uncheckedTrackColor = U.colors.surfaceVariant, uncheckedThumbColor = U.colors.textSecondary, uncheckedBorderColor = U.colors.border),
        )
    }
}
