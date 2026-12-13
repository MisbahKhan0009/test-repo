package app.unsaid.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.unsaid.UnlockedSession
import app.unsaid.data.EntryType
import app.unsaid.data.JournalRepository
import app.unsaid.data.Mood
import app.unsaid.ui.components.ConfirmDialog
import app.unsaid.ui.components.GhostButton
import app.unsaid.ui.components.MoodPicker
import app.unsaid.ui.components.PrimaryButton
import app.unsaid.ui.components.TopBar
import app.unsaid.ui.components.UnsaidTextField
import app.unsaid.ui.nav.sessionVm
import app.unsaid.ui.theme.AmbientBackground
import app.unsaid.ui.theme.LocalReduceMotion
import app.unsaid.ui.theme.SignatureGradient
import app.unsaid.ui.theme.U
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

private data class Snap(val title: String, val body: String, val recipient: String, val mood: Mood?)

/**
 * Editor state for a new entry (draft key "new:<TYPE>") or an edit of an existing one ("edit:<id>").
 * Content is autosaved as an encrypted draft; nothing becomes a journal entry until the user taps Save.
 */
class EditorViewModel(private val journal: JournalRepository, val type: EntryType, val entryId: String?) : ViewModel() {
    private val draftKey = if (entryId == null) "new:${type.name}" else "edit:$entryId"
    var title by mutableStateOf(""); private set
    var body by mutableStateOf(""); private set
    var recipient by mutableStateOf(""); private set
    var mood by mutableStateOf<Mood?>(null); private set
    var loaded by mutableStateOf(false); private set
    var saved by mutableStateOf(false); private set
    var missing by mutableStateOf(false); private set
    var saveError by mutableStateOf(false); private set

    private var baseline = Snap("", "", "", null)
    private var finished = false
    private var job: Job? = null

    init {
        viewModelScope.launch {
            try {
                if (entryId != null) {
                    val e = journal.get(entryId)
                    if (e == null) { missing = true; loaded = true; return@launch }
                    baseline = Snap(e.title.orEmpty(), e.body.orEmpty(), e.recipientLabel.orEmpty(), Mood.fromName(e.mood))
                }
                val d = journal.draft(draftKey)
                val s = if (d != null) Snap(d.title.orEmpty(), d.body.orEmpty(), d.recipientLabel.orEmpty(), Mood.fromName(d.mood)) else baseline
                title = s.title; body = s.body; recipient = s.recipient; mood = s.mood
            } finally { loaded = true }
        }
    }

    private fun snap() = Snap(title, body, recipient, mood)
    val dirty get() = loaded && !saved && snap() != baseline
    val canSave get() = loaded && body.isNotBlank() && !saved

    fun onTitle(v: String) { title = v; changed() }
    fun onBody(v: String) { body = v; changed() }
    fun onRecipient(v: String) { recipient = v; changed() }
    fun onMood(v: Mood?) { mood = v; changed() }

    private fun changed() {
        if (finished) return
        job?.cancel()
        job = viewModelScope.launch { delay(400); persistDraft() }
    }

    private suspend fun persistDraft() {
        if (finished || !loaded) return
        if (snap() == baseline) journal.deleteDraft(draftKey)
        else journal.saveDraft(draftKey, type, title, body, mood, recipient, entryId)
    }

    fun save() {
        if (!canSave) return
        finished = true; job?.cancel()
        viewModelScope.launch {
            try {
                if (entryId == null) journal.saveText(draftKey, type, title, body, mood, recipient)
                else journal.updateText(entryId, title, body, mood, recipient)
                saved = true
            } catch (e: Exception) { finished = false; saveError = true }
        }
    }

    fun discard(done: () -> Unit) {
        finished = true; job?.cancel()
        viewModelScope.launch { journal.deleteDraft(draftKey); done() }
    }

    /** Leave but keep the autosaved draft. */
    fun keepDraft(done: () -> Unit) {
        job?.cancel()
        viewModelScope.launch { persistDraft(); done() }
    }

    fun dismissError() { saveError = false }

    /** Runs when the session locks or the screen is torn down: never lose the last few keystrokes. */
    override fun onCleared() {
        if (!finished && loaded && !saved) runBlocking { runCatching { persistDraft() } }
    }
}

@Composable
fun EditorScreen(session: UnlockedSession, type: EntryType, entryId: String?, onClose: () -> Unit, onFinished: () -> Unit) {
    val vm = sessionVm(session, key = "editor:$type:$entryId") { EditorViewModel(session.journal, type, entryId) }
    var confirmExit by remember { mutableStateOf(false) }
    val isLetter = type == EntryType.UNSENT_LETTER

    BackHandler(enabled = !vm.saved) { if (vm.dirty) confirmExit = true else onClose() }

    if (vm.saved) { SaveConfirmation(onFinished); return }

    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
        TopBar(
            title = when { entryId != null -> "Edit"; isLetter -> "Unsent letter"; else -> "Write" },
            onBack = { if (vm.dirty) confirmExit = true else onClose() },
            actions = { GhostButton("Save", { vm.save() }, enabled = vm.canSave) },
        )
        if (!vm.loaded) return@Column
        if (vm.missing) {
            Text("This entry couldn’t be found.", color = U.colors.textSecondary, modifier = Modifier.padding(24.dp))
            return@Column
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (isLetter) UnsaidTextField(vm.recipient, vm::onRecipient, "To (optional)", keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words))
            UnsaidTextField(vm.title, vm::onTitle, "Title (optional)", keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            UnsaidTextField(
                vm.body, vm::onBody, if (isLetter) "Dear…" else "Write whatever you need to.", singleLine = false, minLines = 9,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            if (isLetter) Text("This letter isn’t sent anywhere. It stays here, private.", style = MaterialTheme.typography.bodySmall, color = U.colors.textSecondary)
            MoodPicker(vm.mood, vm::onMood)
            Spacer(Modifier.height(8.dp))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            GhostButton("Discard", { if (vm.dirty) confirmExit = true else vm.discard(onClose) }, destructive = true)
            Spacer(Modifier.weight(1f))
            PrimaryButton("Save", { vm.save() }, enabled = vm.canSave)
        }
    }

    if (confirmExit) {
        ConfirmDialog(
            title = "Discard what you’ve written?",
            text = "Or keep it as a draft and come back to it whenever you like.",
            confirm = "Discard", destructive = true,
            onConfirm = { confirmExit = false; vm.discard(onClose) },
            onDismiss = { confirmExit = false }, dismissLabel = "Keep writing",
            extra = { GhostButton("Keep as draft", { confirmExit = false; vm.keepDraft(onClose) }) },
        )
    }
    if (vm.saveError) {
        ConfirmDialog("Couldn’t save", "Something went wrong saving this on your device. Your words are still here. Please try again.", "Try again", { vm.dismissError(); vm.save() }, vm::dismissError)
    }
}

/** Brief soft glow + the gentle save message (SRS 5.5 / 5.8). */
@Composable
fun SaveConfirmation(onDone: () -> Unit) {
    val reduce = LocalReduceMotion.current
    val glow = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (!reduce) glow.animateTo(1f, tween(900))
        delay(if (reduce) 1200 else 900)
        onDone()
    }
    AmbientBackground(SignatureGradient.Mosslight, strength = 0.9f) {
        Box(Modifier.fillMaxSize().alpha(glow.value).background1(), contentAlignment = Alignment.Center) {}
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("You can leave it here.", style = MaterialTheme.typography.headlineMedium, color = U.colors.textPrimary)
        }
    }
}

private fun Modifier.background1(): Modifier = this.then(
    Modifier.background(Brush.radialGradient(listOf(Color(0x5575F0B5), Color.Transparent))),
)
