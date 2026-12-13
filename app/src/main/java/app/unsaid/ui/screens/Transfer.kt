package app.unsaid.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.unsaid.AppContainer
import app.unsaid.UnlockedSession
import app.unsaid.data.archive.ArchiveError
import app.unsaid.data.archive.ArchiveException
import app.unsaid.data.archive.ArchiveService
import app.unsaid.data.archive.ImportMode
import app.unsaid.ui.components.Card
import app.unsaid.ui.components.ConfirmDialog
import app.unsaid.ui.components.PrimaryButton
import app.unsaid.ui.components.SecondaryButton
import app.unsaid.ui.components.SectionLabel
import app.unsaid.ui.components.TopBar
import app.unsaid.ui.components.UnsaidTextField
import app.unsaid.ui.nav.sessionVm
import app.unsaid.ui.theme.U
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate

sealed interface TransferState {
    data object Idle : TransferState
    data class Working(val what: String) : TransferState
    data class Done(val message: String) : TransferState
    data class Failed(val message: String) : TransferState
}

class TransferViewModel(private val archive: ArchiveService) : ViewModel() {
    private val _state = MutableStateFlow<TransferState>(TransferState.Idle)
    val state: StateFlow<TransferState> = _state

    fun export(uri: Uri, password: CharArray) {
        _state.value = TransferState.Working("Encrypting and exporting…")
        viewModelScope.launch {
            _state.value = try {
                archive.export(uri, password); TransferState.Done("Your encrypted archive was saved. Keep its password safe: it can’t be recovered.")
            } catch (e: Exception) { TransferState.Failed("The export didn’t finish, and no file was kept. Please try again.") }
            finally { password.fill('0') }
        }
    }

    fun import(uri: Uri, password: CharArray, mode: ImportMode) {
        _state.value = TransferState.Working("Checking and importing…")
        viewModelScope.launch {
            _state.value = try {
                val r = archive.import(uri, password, mode)
                TransferState.Done(
                    "Imported ${r.imported} ${if (r.imported == 1) "entry" else "entries"}" +
                        if (r.skippedDuplicates > 0) " (${r.skippedDuplicates} already here, skipped)." else ".",
                )
            } catch (e: ArchiveException) {
                TransferState.Failed(
                    when (e.kind) {
                        ArchiveError.WRONG_PASSWORD_OR_TAMPERED -> "That archive couldn’t be opened. Check the password, or the file may be damaged. Nothing was changed."
                        ArchiveError.UNSUPPORTED_VERSION -> "That archive was made by a version of Unsaid this one can’t read. Nothing was changed."
                        ArchiveError.TOO_LARGE -> "That archive is larger than Unsaid can safely import. Nothing was changed."
                        ArchiveError.MALFORMED -> "That file doesn’t look like an Unsaid archive. Nothing was changed."
                    },
                )
            } catch (e: Exception) { TransferState.Failed("The import didn’t finish. Nothing was changed.") }
            finally { password.fill('0') }
        }
    }

    fun reset() { _state.value = TransferState.Idle }
}

@Composable
fun TransferScreen(container: AppContainer, session: UnlockedSession, onBack: () -> Unit) {
    val vm = sessionVm(session, key = "transfer") { TransferViewModel(session.archive) }
    val state by vm.state.collectAsState()

    var exportPw by remember { mutableStateOf(false) }
    var pendingPw by remember { mutableStateOf<CharArray?>(null) }
    var importUri by remember { mutableStateOf<Uri?>(null) }
    var replaceConfirm by remember { mutableStateOf<ImportMode?>(null) }
    var importPw by remember { mutableStateOf("") }

    val createLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        container.endExternalFlow()
        val pw = pendingPw; pendingPw = null
        if (uri != null && pw != null) vm.export(uri, pw) else pw?.fill('0')
    }
    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        container.endExternalFlow(); if (uri != null) importUri = uri
    }
    val busy = state is TransferState.Working

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        TopBar("Export & import", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionLabel("Export")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Make an encrypted archive of your entries and recordings. You choose where it’s saved and set its own password. The key to your journal is never included.", style = MaterialTheme.typography.bodyMedium, color = U.colors.textSecondary)
                    Text("Once the file leaves this app it can be copied anywhere. Only the password protects it, and the password can’t be recovered.", style = MaterialTheme.typography.bodyMedium, color = U.colors.textSecondary)
                    PrimaryButton("Export encrypted archive", { exportPw = true }, Modifier.fillMaxWidth(), enabled = !busy)
                }
            }
            SectionLabel("Import")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Bring entries back from an Unsaid archive. You’ll need its password. Existing entries are never overwritten unless you choose to replace.", style = MaterialTheme.typography.bodyMedium, color = U.colors.textSecondary)
                    SecondaryButton("Choose an archive…", { container.beginExternalFlow(); openLauncher.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth(), enabled = !busy)
                }
            }
            Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
                when (val s = state) {
                    is TransferState.Working -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(color = U.colors.primary, modifier = Modifier.padding(4.dp))
                        Text(s.what, color = U.colors.textPrimary)
                    }
                    is TransferState.Done -> Text(s.message, color = U.colors.primaryGlow)
                    is TransferState.Failed -> Text(s.message, color = U.colors.error)
                    TransferState.Idle -> {}
                }
            }
        }
    }

    if (exportPw) {
        var a by remember { mutableStateOf("") }; var b by remember { mutableStateOf("") }
        val ok = a.length >= 8 && a == b
        ConfirmDialog(
            "Set an archive password", "Use at least 8 characters. You’ll need it to import this archive. It can’t be recovered.", "Choose location",
            confirmEnabled = ok,
            onConfirm = {
                pendingPw = a.toCharArray(); exportPw = false
                container.beginExternalFlow()
                createLauncher.launch("unsaid-archive-${LocalDate.now()}.unsaid")
            },
            onDismiss = { exportPw = false },
            extra = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    UnsaidTextField(a, { a = it }, "Archive password", keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), visualTransformation = PasswordVisualTransformation())
                    UnsaidTextField(b, { b = it }, "Confirm password", keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), visualTransformation = PasswordVisualTransformation(), isError = b.isNotEmpty() && a != b, supporting = if (b.isNotEmpty() && a != b) "Passwords don’t match" else null)
                }
            },
        )
    }

    importUri?.let { uri ->
        ConfirmDialog(
            "Import archive", "Enter the archive’s password. Merge adds entries you don’t already have. Replace erases what’s here first.", "Merge",
            confirmEnabled = importPw.isNotEmpty(),
            onConfirm = { vm.import(uri, importPw.toCharArray(), ImportMode.MERGE); importPw = ""; importUri = null },
            onDismiss = { importUri = null; importPw = "" },
            extra = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    UnsaidTextField(importPw, { importPw = it }, "Archive password", keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), visualTransformation = PasswordVisualTransformation())
                    app.unsaid.ui.components.GhostButton("Replace everything instead…", { if (importPw.isNotEmpty()) replaceConfirm = ImportMode.REPLACE }, destructive = true, enabled = importPw.isNotEmpty())
                }
            },
        )
    }

    if (replaceConfirm != null) {
        ConfirmDialog(
            "Replace everything?", "All current entries and recordings on this device will be permanently erased and replaced by the archive’s contents. This can’t be undone.", "Replace", destructive = true,
            onConfirm = {
                val u = importUri
                replaceConfirm = null
                if (u != null) { vm.import(u, importPw.toCharArray(), ImportMode.REPLACE) }
                importPw = ""; importUri = null
            },
            onDismiss = { replaceConfirm = null },
        )
    }
}

