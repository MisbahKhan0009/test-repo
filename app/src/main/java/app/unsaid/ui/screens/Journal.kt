package app.unsaid.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.unsaid.UnlockedSession
import app.unsaid.data.EntryFilter
import app.unsaid.data.EntryType
import app.unsaid.data.JournalRepository
import app.unsaid.data.Mood
import app.unsaid.data.db.EntrySummary
import app.unsaid.ui.components.EntryRow
import app.unsaid.ui.components.GentleMessage
import app.unsaid.ui.components.GhostButton
import app.unsaid.ui.components.MoodChip
import app.unsaid.ui.components.SectionLabel
import app.unsaid.ui.components.TopBar
import app.unsaid.ui.nav.sessionVm
import app.unsaid.ui.theme.U
import app.unsaid.util.DateLabels
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.ZoneId

sealed interface ListState {
    data object Loading : ListState
    data class Ready(val items: List<EntrySummary>) : ListState
    data object Error : ListState
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class JournalViewModel(journal: JournalRepository) : ViewModel() {
    val filter = MutableStateFlow(EntryFilter())
    val total = journal.observeCount().catch { emit(0) }.stateIn(viewModelScope, SharingStarted.Eagerly, -1)
    val state = filter.debounce(120).flatMapLatest { f ->
        journal.observe(f).map<List<EntrySummary>, ListState> { ListState.Ready(it) }.onStart { emit(ListState.Loading) }.catch { emit(ListState.Error) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ListState.Loading)

    fun update(f: (EntryFilter) -> EntryFilter) { filter.value = f(filter.value) }
}

private enum class DatePreset(val label: String) { ANY("Any time"), TODAY("Today"), WEEK("Past 7 days"), MONTH("Past 30 days"), CUSTOM("Choose dates…") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JournalScreen(session: UnlockedSession, searchMode: Boolean, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val vm = sessionVm(session, key = "journal:$searchMode") { JournalViewModel(session.journal) }
    val f by vm.filter.collectAsState()
    val state by vm.state.collectAsState()
    val total by vm.total.collectAsState()
    var datePreset by remember { mutableStateOf(DatePreset.ANY) }
    var showMoods by remember { mutableStateOf(false) }
    var showDates by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (searchMode) runCatching { focus.requestFocus() } }

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        TopBar(if (searchMode) "Search" else "Journal", onBack)
        OutlinedTextField(
            f.query, { q -> vm.update { it.copy(query = q) } },
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(focus),
            placeholder = { Text("Search your entries") }, singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = { if (f.query.isNotEmpty()) IconButton({ vm.update { it.copy(query = "") } }) { Icon(Icons.Rounded.Close, "Clear search") } },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = U.colors.primary, unfocusedBorderColor = U.colors.border, focusedTextColor = U.colors.textPrimary,
                unfocusedTextColor = U.colors.textPrimary, cursorColor = U.colors.primaryGlow, focusedLeadingIconColor = U.colors.primaryGlow,
                unfocusedLeadingIconColor = U.colors.textSecondary, focusedTrailingIconColor = U.colors.textSecondary, unfocusedTrailingIconColor = U.colors.textSecondary,
                focusedPlaceholderColor = U.colors.textSecondary, unfocusedPlaceholderColor = U.colors.textSecondary,
            ),
        )
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MoodChip("All", f.type == null) { vm.update { it.copy(type = null) } }
            EntryType.values().forEach { t -> MoodChip(t.label, f.type == t) { vm.update { it.copy(type = if (f.type == t) null else t) } } }
            Box {
                MoodChip(f.mood?.label?.let { "Mood: $it" } ?: "Mood", f.mood != null) { showMoods = true }
                DropdownMenu(showMoods, { showMoods = false }) {
                    DropdownMenuItem(text = { Text("Any mood") }, onClick = { vm.update { it.copy(mood = null) }; showMoods = false })
                    Mood.values().forEach { m -> DropdownMenuItem(text = { Text(m.label) }, onClick = { vm.update { it.copy(mood = m) }; showMoods = false }) }
                }
            }
            Box {
                MoodChip(if (datePreset == DatePreset.ANY) "Date" else datePreset.label, datePreset != DatePreset.ANY) { showDates = true }
                DropdownMenu(showDates, { showDates = false }) {
                    DatePreset.values().forEach { p ->
                        DropdownMenuItem(text = { Text(p.label) }, onClick = {
                            showDates = false
                            val zone = ZoneId.systemDefault(); val today = LocalDate.now(zone)
                            when (p) {
                                DatePreset.ANY -> { datePreset = p; vm.update { it.copy(fromMs = null, toMsExclusive = null) } }
                                DatePreset.TODAY -> { datePreset = p; vm.update { it.copy(fromMs = DateLabels.startOfDay(today), toMsExclusive = DateLabels.startOfDay(today.plusDays(1))) } }
                                DatePreset.WEEK -> { datePreset = p; vm.update { it.copy(fromMs = DateLabels.startOfDay(today.minusDays(6)), toMsExclusive = DateLabels.startOfDay(today.plusDays(1))) } }
                                DatePreset.MONTH -> { datePreset = p; vm.update { it.copy(fromMs = DateLabels.startOfDay(today.minusDays(29)), toMsExclusive = DateLabels.startOfDay(today.plusDays(1))) } }
                                DatePreset.CUSTOM -> showPicker = true
                            }
                        })
                    }
                }
            }
        }
        if (f.isActive) GhostButton("Clear filters", { datePreset = DatePreset.ANY; vm.update { EntryFilter() } }, Modifier.padding(horizontal = 8.dp))

        when (val s = state) {
            ListState.Loading -> Box(Modifier.fillMaxSize()) {}
            ListState.Error -> GentleMessage("Something went wrong loading your entries.", "Your entries are safe. Please go back and try again.")
            is ListState.Ready -> {
                if (s.items.isEmpty()) {
                    when {
                        total == 0 -> GentleMessage("Nothing here yet. Whenever you’re ready.")
                        f.isActive -> GentleMessage("Nothing matches that.", "Try different words, or clear the filters.")
                        else -> GentleMessage("Nothing here yet. Whenever you’re ready.")
                    }
                } else if (searchMode && !f.isActive) {
                    GentleMessage("Search your words, titles and moods.", "Everything stays on this device.")
                } else {
                    val grouped = remember(s.items) { s.items.groupBy { DateLabels.group(it.updatedAt) }.toList() }
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        grouped.forEach { (label, list) ->
                            item(key = "h:$label") { SectionLabel(label, Modifier.padding(top = 8.dp)) }
                            items(list, key = { it.id }) { e -> EntryRow(e, onClick = { onOpen(e.id) }) }
                        }
                    }
                }
            }
        }
    }

    if (showPicker) {
        val st = rememberDateRangePickerState()
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val a = st.selectedStartDateMillis; val b = st.selectedEndDateMillis ?: a
                    if (a != null && b != null) {
                        // picker returns UTC midnights; convert to the local calendar day
                        val zone = ZoneId.systemDefault()
                        val from = java.time.Instant.ofEpochMilli(a).atZone(ZoneId.of("UTC")).toLocalDate()
                        val to = java.time.Instant.ofEpochMilli(b).atZone(ZoneId.of("UTC")).toLocalDate()
                        datePreset = DatePreset.CUSTOM
                        vm.update { it.copy(fromMs = DateLabels.startOfDay(from, zone), toMsExclusive = DateLabels.startOfDay(to.plusDays(1), zone)) }
                    }
                    showPicker = false
                }) { Text("Apply") }
            },
            dismissButton = { TextButton({ showPicker = false }) { Text("Cancel") } },
        ) { DateRangePicker(st, Modifier.padding(0.dp), title = { Text("Choose dates", Modifier.padding(16.dp)) }, headline = null, showModeToggle = false) }
    }
}

