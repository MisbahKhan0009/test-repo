package app.unsaid.ui.nav

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.unsaid.ui.theme.U
import kotlinx.coroutines.delay
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.unsaid.AppContainer
import app.unsaid.UnlockedSession
import app.unsaid.data.EntryType
import app.unsaid.ui.screens.CaptureScreen
import app.unsaid.ui.screens.ChangePasscodeScreen
import app.unsaid.ui.screens.DetailScreen
import app.unsaid.ui.screens.EditorScreen
import app.unsaid.ui.screens.HomeScreen
import app.unsaid.ui.screens.JournalScreen
import app.unsaid.ui.screens.PrivacyScreen
import app.unsaid.ui.screens.RecorderScreen
import app.unsaid.ui.screens.SettingsScreen
import app.unsaid.ui.screens.TransferScreen

object Routes {
    const val HOME = "home"
    const val CAPTURE = "capture"
    const val EDITOR = "editor/{type}?entryId={entryId}"
    fun editor(type: EntryType, entryId: String? = null) = "editor/${type.name}" + (entryId?.let { "?entryId=$it" } ?: "")
    const val RECORDER = "recorder"
    const val JOURNAL = "journal"
    const val SEARCH = "search"
    const val DETAIL = "detail/{id}"
    fun detail(id: String) = "detail/$id"
    const val SETTINGS = "settings"
    const val PASSCODE = "passcode"
    const val TRANSFER = "transfer"
    const val PRIVACY = "privacy"
}

@Composable
fun MainNav(container: AppContainer, session: UnlockedSession, activity: FragmentActivity) {
    val nav = rememberNavController()
    val goHome: () -> Unit = { nav.popBackStack(Routes.HOME, inclusive = false) }
    val back: () -> Unit = { nav.popBackStack() }
    Box {
    NavHost(
        nav, startDestination = Routes.HOME,
        enterTransition = { fadeIn(androidx.compose.animation.core.tween(280)) },
        exitTransition = { fadeOut(androidx.compose.animation.core.tween(200)) },
        popEnterTransition = { fadeIn(androidx.compose.animation.core.tween(280)) },
        popExitTransition = { fadeOut(androidx.compose.animation.core.tween(200)) },
    ) {
        composable(Routes.HOME) {
            HomeScreen(
                container, session,
                onLetOut = { nav.navigate(Routes.CAPTURE) },
                onWrite = { nav.navigate(Routes.editor(EntryType.TEXT)) },
                onSpeak = { nav.navigate(Routes.RECORDER) },
                onJournal = { nav.navigate(Routes.JOURNAL) },
                onSearch = { nav.navigate(Routes.SEARCH) },
                onSettings = { nav.navigate(Routes.SETTINGS) },
                onOpen = { nav.navigate(Routes.detail(it)) },
                onContinueDraft = { nav.navigate(Routes.editor(it)) },
            )
        }
        composable(Routes.CAPTURE) {
            CaptureScreen(
                onBack = back,
                onWrite = { nav.navigate(Routes.editor(EntryType.TEXT)) { popUpTo(Routes.CAPTURE) { inclusive = true } } },
                onSpeak = { nav.navigate(Routes.RECORDER) { popUpTo(Routes.CAPTURE) { inclusive = true } } },
                onLetter = { nav.navigate(Routes.editor(EntryType.UNSENT_LETTER)) { popUpTo(Routes.CAPTURE) { inclusive = true } } },
            )
        }
        composable(
            Routes.EDITOR,
            arguments = listOf(
                navArgument("type") { type = NavType.StringType },
                navArgument("entryId") { type = NavType.StringType; nullable = true; defaultValue = null },
            ),
        ) { e ->
            val type = EntryType.valueOf(e.arguments!!.getString("type")!!)
            EditorScreen(session, type, e.arguments?.getString("entryId"), onClose = back, onFinished = goHome)
        }
        composable(Routes.RECORDER) { RecorderScreen(container, session, onClose = back, onFinished = goHome, onWriteInstead = {
            nav.navigate(Routes.editor(EntryType.TEXT)) { popUpTo(Routes.RECORDER) { inclusive = true } }
        }) }
        composable(Routes.JOURNAL) { JournalScreen(session, searchMode = false, onBack = back, onOpen = { nav.navigate(Routes.detail(it)) }) }
        composable(Routes.SEARCH) { JournalScreen(session, searchMode = true, onBack = back, onOpen = { nav.navigate(Routes.detail(it)) }) }
        composable(Routes.DETAIL, arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
            DetailScreen(
                session, e.arguments!!.getString("id")!!, onBack = back,
                onEdit = { id, type -> nav.navigate(Routes.editor(type, id)) },
                onDeleted = back,
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                container, session, activity, onBack = back,
                onPasscode = { nav.navigate(Routes.PASSCODE) }, onTransfer = { nav.navigate(Routes.TRANSFER) },
                onPrivacy = { nav.navigate(Routes.PRIVACY) },
            )
        }
        composable(Routes.PASSCODE) { ChangePasscodeScreen(container, onBack = back) }
        composable(Routes.TRANSFER) { TransferScreen(container, session, onBack = back) }
        composable(Routes.PRIVACY) { PrivacyScreen(onBack = back) }
    }
    NoticePill(session, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun NoticePill(session: UnlockedSession, modifier: Modifier) {
    val msg by session.notice.collectAsState()
    LaunchedEffect(msg) { if (msg != null) { delay(3500); session.notice.value = null } }
    msg?.let {
        Text(
            it, color = U.colors.textPrimary, style = MaterialTheme.typography.bodyMedium,
            modifier = modifier.navigationBarsPadding().padding(24.dp).clip(RoundedCornerShape(20.dp))
                .background(U.colors.surfaceVariant).padding(horizontal = 20.dp, vertical = 12.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

