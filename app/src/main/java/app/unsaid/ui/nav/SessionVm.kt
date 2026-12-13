package app.unsaid.ui.nav

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.unsaid.UnlockedSession

/**
 * ViewModels holding decrypted content are owned by the unlocked session's ViewModelStore, which is cleared
 * (cancelling all work and dropping state) the instant the app locks.
 */
@Composable
inline fun <reified T : ViewModel> sessionVm(session: UnlockedSession, key: String? = null, crossinline create: () -> T): T =
    viewModel(viewModelStoreOwner = session, key = key, factory = viewModelFactory { initializer { create() } })
