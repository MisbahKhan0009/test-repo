package app.unsaid.ui

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import app.unsaid.AppContainer
import app.unsaid.data.ThemeChoice
import app.unsaid.security.SessionKeys
import app.unsaid.ui.nav.MainNav
import app.unsaid.ui.screens.LockScreen
import app.unsaid.ui.screens.SetupFlow
import app.unsaid.ui.screens.WelcomeScreen
import app.unsaid.ui.theme.UnsaidTheme

/**
 * Top-level state machine. Protected screens are composed ONLY while a session is unlocked, so they are
 * unreachable before authentication and are removed immediately on lock.
 */
@Composable
fun AppRoot(container: AppContainer, activity: FragmentActivity) {
    val settings by container.settings.state.collectAsState()
    val session by container.session.collectAsState()
    val setUp by container.isSetUp.collectAsState()
    var pendingKeys by remember { mutableStateOf<SessionKeys?>(null) }

    val ctx = LocalContext.current
    val systemAnimationsOff = remember {
        Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }

    UnsaidTheme(neutral = settings.theme == ThemeChoice.DARK_NEUTRAL, reduceMotion = settings.reduceMotion || systemAnimationsOff) {
        Box(Modifier.fillMaxSize().background(app.unsaid.ui.theme.U.colors.background)) {
            val s = session
            when {
                !setUp || pendingKeys != null -> {
                    if (!settings.onboardingSeen && pendingKeys == null) {
                        WelcomeScreen(onContinue = { container.settings.update { it.copy(onboardingSeen = true) } })
                    } else {
                        SetupFlow(container, activity, onKeysCreated = { pendingKeys = it }, onFinished = {
                            pendingKeys?.let { container.onUnlocked(it) }
                            pendingKeys = null
                        })
                    }
                }
                s == null -> LockScreen(container, activity)
                else -> key(s.id) { MainNav(container, s, activity) }
            }
        }
    }
}
