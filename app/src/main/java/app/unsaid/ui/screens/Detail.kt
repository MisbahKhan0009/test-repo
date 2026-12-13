package app.unsaid.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewModelScope
import app.unsaid.UnlockedSession
import app.unsaid.data.AudioStore
import app.unsaid.data.EntryType
import app.unsaid.data.JournalRepository
import app.unsaid.data.Mood
import app.unsaid.data.db.EntryEntity
import app.unsaid.platform.PcmPlayer
import app.unsaid.ui.components.AudioPlayerCard
import app.unsaid.ui.components.ConfirmDialog
import app.unsaid.ui.components.GentleMessage
import app.unsaid.ui.components.TopBar
import app.unsaid.ui.nav.sessionVm
import app.unsaid.ui.theme.AmbientBackground
import app.unsaid.ui.theme.SignatureGradient
import app.unsaid.ui.theme.U
import app.unsaid.util.DateLabels
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class DetailViewModel(private val journal: JournalRepository, audio: AudioStore, private val id: String, private val onDeleted: () -> Unit = {}) : ViewModel() {
    sealed interface S { data object Loading : S; data object Missing : S; data class Found(val e: EntryEntity) : S }
    val state = journal.observeEntry(id).catch { emit(null) }
        .let { f -> kotlinx.coroutines.flow.flow<S> { emit(S.Loading); f.collect { emit(if (it == null) S.Missing else S.Found(it)) } } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, S.Loading)
    val player = PcmPlayer(audio)
    var deleteError by mutableStateOf(false); private set
    private var audioLoaded: String? = null

    fun loadAudio(fileId: String) { if (audioLoaded != fileId) { audioLoaded = fileId; player.load(fileId) } }
    fun togglePlay() { if (player.state.value.isPlaying) player.pause() else player.play() }

    fun delete(done: () -> Unit) {
        player.release()
        viewModelScope.launch {
            try { journal.delete(id); onDeleted(); done() } catch (e: Exception) { deleteError = true }
        }
    }
    fun dismissError() { deleteError = false }

    override fun onCleared() { player.release() } // stops playback when leaving the screen or locking
}

@Composable
fun DetailScreen(session: UnlockedSession, id: String, onBack: () -> Unit, onEdit: (String, EntryType) -> Unit, onDeleted: () -> Unit) {
    val vm = sessionVm(session, key = "detail:$id") { DetailViewModel(session.journal, session.audio, id) { session.notice.value = "Entry deleted." } }
    val state by vm.state.collectAsState()
    val player by vm.player.state.collectAsState()
    var confirmDelete by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.player.pause() }

    AmbientBackground(SignatureGradient.Mosslight, strength = 0.55f, grain = 0.10f) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            val e = (state as? DetailViewModel.S.Found)?.e
            TopBar("", onBack, actions = {
                if (e != null) {
                    if (e.type != EntryType.AUDIO.name) {
                        IconButton({ onEdit(e.id, EntryType.valueOf(e.type)) }) { Icon(Icons.Rounded.Edit, "Edit entry", tint = U.colors.textPrimary) }
                    }
                    IconButton({ confirmDelete = true }) { Icon(Icons.Rounded.Delete, "Delete entry", tint = U.colors.error) }
                }
            })
            when (val s = state) {
                DetailViewModel.S.Loading -> {}
                DetailViewModel.S.Missing -> GentleMessage("This entry isn’t here anymore.")
                is DetailViewModel.S.Found -> {
                    val type = EntryType.valueOf(s.e.type)
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(DateLabels.full(s.e.createdAt), style = MaterialTheme.typography.labelMedium, color = U.colors.textSecondary)
                        if (s.e.updatedAt != s.e.createdAt) Text("Edited ${DateLabels.full(s.e.updatedAt)}", style = MaterialTheme.typography.labelMedium, color = U.colors.textSecondary)
                        if (type == EntryType.UNSENT_LETTER) {
                            Text("Unsent letter" + (s.e.recipientLabel?.let { " to $it" } ?: ""), style = MaterialTheme.typography.titleMedium, color = U.colors.primaryGlow)
                        }
                        Text(
                            s.e.title?.takeIf { it.isNotBlank() } ?: when (type) { EntryType.AUDIO -> "Voice entry"; EntryType.UNSENT_LETTER -> "Unsent letter"; else -> "Untitled entry" },
                            style = MaterialTheme.typography.headlineMedium, color = U.colors.textPrimary,
                        )
                        Mood.fromName(s.e.mood)?.let { Text("Feeling: ${it.label}", style = MaterialTheme.typography.titleSmall, color = U.colors.textSecondary) }
                        Spacer(Modifier.height(4.dp))
                        if (type == EntryType.AUDIO) {
                            val fid = s.e.audioFileId
                            if (fid == null) Text("This recording is missing.", color = U.colors.error)
                            else {
                                LaunchedEffect(fid) { vm.loadAudio(fid) }
                                AudioPlayerCard(player, vm::togglePlay, vm.player::seekTo, Modifier.fillMaxWidth())
                            }
                        } else {
                            SelectionContainer { Text(s.e.body.orEmpty(), style = MaterialTheme.typography.bodyLarge, color = U.colors.textPrimary) }
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        ConfirmDialog(
            "Delete this entry?", "It will be permanently removed from this device. This can’t be undone.", "Delete", destructive = true,
            onConfirm = { confirmDelete = false; vm.delete(onDeleted) }, onDismiss = { confirmDelete = false },
        )
    }
    if (vm.deleteError) ConfirmDialog("Couldn’t delete", "Something went wrong. Please try again.", "Try again", { vm.dismissError(); confirmDelete = true }, vm::dismissError)
}
