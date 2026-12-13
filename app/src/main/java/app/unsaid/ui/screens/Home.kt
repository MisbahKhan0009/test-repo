package app.unsaid.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mail
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.unsaid.AppContainer
import app.unsaid.UnlockedSession
import app.unsaid.data.EntryFilter
import app.unsaid.data.EntryType
import app.unsaid.data.JournalRepository
import app.unsaid.data.db.EntrySummary
import app.unsaid.ui.components.Card
import app.unsaid.ui.components.EntryRow
import app.unsaid.ui.components.GhostButton
import app.unsaid.ui.components.PrimaryButton
import app.unsaid.ui.components.SecondaryButton
import app.unsaid.ui.components.SectionLabel
import app.unsaid.ui.nav.sessionVm
import app.unsaid.ui.theme.AmbientBackground
import app.unsaid.ui.theme.SignatureGradient
import app.unsaid.ui.theme.U
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn

class HomeViewModel(journal: JournalRepository) : ViewModel() {
    val recent = journal.observe(EntryFilter(), limit = 3).catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList<EntrySummary>())
    val count = journal.observeCount().catch { emit(0) }.stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    val hasDraft = journal.observeHasNewDraft().catch { emit(0) }.stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    private val journalRef = journal
    suspend fun draftType(): EntryType = journalRef.draft("new:UNSENT_LETTER")?.let { EntryType.UNSENT_LETTER } ?: EntryType.TEXT
}

@Composable
fun HomeScreen(
    container: AppContainer, session: UnlockedSession,
    onLetOut: () -> Unit, onWrite: () -> Unit, onSpeak: () -> Unit, onJournal: () -> Unit, onSearch: () -> Unit,
    onSettings: () -> Unit, onOpen: (String) -> Unit, onContinueDraft: (EntryType) -> Unit,
) {
    val vm = sessionVm(session) { HomeViewModel(session.journal) }
    val recent by vm.recent.collectAsState()
    val count by vm.count.collectAsState()
    val drafts by vm.hasDraft.collectAsState()
    var draftType by remember { mutableStateOf(EntryType.TEXT) }
    LaunchedEffect(drafts) { if (drafts > 0) draftType = vm.draftType() }

    AmbientBackground(SignatureGradient.DeepCanopy) {
        Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Unsaid", style = MaterialTheme.typography.titleLarge, color = U.colors.textPrimary, modifier = Modifier.weight(1f).padding(start = 4.dp))
                IconButton(onSearch, Modifier.size(48.dp)) { Icon(Icons.Rounded.Search, "Search journal", tint = U.colors.textPrimary) }
                IconButton({ container.lock() }, Modifier.size(48.dp)) { Icon(Icons.Rounded.Lock, "Lock now", tint = U.colors.textPrimary) }
                IconButton(onSettings, Modifier.size(48.dp)) { Icon(Icons.Rounded.Settings, "Settings", tint = U.colors.textPrimary) }
            }
            Spacer(Modifier.height(36.dp))
            Text("What’s weighing on you?", style = MaterialTheme.typography.displaySmall, color = U.colors.textPrimary, modifier = Modifier.padding(horizontal = 4.dp))
            Spacer(Modifier.height(28.dp))
            PrimaryButton("Let it out", onLetOut, Modifier.fillMaxWidth())
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SecondaryButton("Write", onWrite, Modifier.weight(1f), icon = Icons.Rounded.Edit)
                SecondaryButton("Speak", onSpeak, Modifier.weight(1f), icon = Icons.Rounded.Mic)
            }
            if (drafts > 0) {
                Spacer(Modifier.height(20.dp))
                Card(Modifier.fillMaxWidth(), onClick = { onContinueDraft(draftType) }) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Pick up where you left off", style = MaterialTheme.typography.titleMedium, color = U.colors.textPrimary)
                            Text("Your unfinished words are saved on this device.", style = MaterialTheme.typography.bodyMedium, color = U.colors.textSecondary)
                        }
                    }
                }
            }
            Spacer(Modifier.height(32.dp))
            if (count == 0) {
                Text(
                    "Nothing here yet. Whenever you’re ready.", style = MaterialTheme.typography.bodyLarge, color = U.colors.textSecondary,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    SectionLabel("Recent", Modifier.weight(1f))
                    GhostButton("Journal", onJournal)
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    recent.forEach { EntryRow(it, onClick = { onOpen(it.id) }) }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun CaptureScreen(onBack: () -> Unit, onWrite: () -> Unit, onSpeak: () -> Unit, onLetter: () -> Unit) {
    AmbientBackground(SignatureGradient.EmeraldVeil, strength = 0.75f) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 20.dp)) {
            app.unsaid.ui.components.TopBar("", onBack)
            Spacer(Modifier.height(16.dp))
            Text("However it comes out is fine.", style = MaterialTheme.typography.displaySmall, color = U.colors.textPrimary, modifier = Modifier.padding(horizontal = 4.dp))
            Spacer(Modifier.height(32.dp))
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                CaptureTile("Write", "Put it into words.", Icons.Rounded.Edit, onWrite)
                CaptureTile("Speak", "Say whatever you need to.", Icons.Rounded.Mic, onSpeak)
                CaptureTile("Unsent letter", "Write to someone. It stays here.", Icons.Rounded.Mail, onLetter)
            }
        }
    }
}

@Composable
private fun CaptureTile(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 22.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = U.colors.primaryGlow, modifier = Modifier.size(28.dp))
            Spacer(Modifier.size(18.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleLarge, color = U.colors.textPrimary)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = U.colors.textSecondary)
            }
        }
    }
}

