package app.unsaid

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import app.unsaid.data.SettingsStore
import app.unsaid.data.db.UnsaidDatabase
import app.unsaid.platform.BiometricVault
import app.unsaid.platform.Reminders
import app.unsaid.security.AndroidKeystoreProtector
import app.unsaid.security.AuthManager
import app.unsaid.security.FileSecurityStore
import app.unsaid.security.SessionKeys
import app.unsaid.security.UnlockResult
import app.unsaid.util.SecureFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/** Hand-rolled service locator: the app is small enough that a DI framework would be ceremony. */
class AppContainer(private val app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = SettingsStore(app)
    private val protector = AndroidKeystoreProtector()
    val auth = AuthManager(FileSecurityStore(File(app.filesDir, "security.json")), protector)
    val biometric = BiometricVault(app)

    /** True once a passcode exists. Journal screens are unreachable until this is true AND a session is unlocked. */
    val isSetUp = MutableStateFlow(auth.isSetUp())

    private val _session = MutableStateFlow<UnlockedSession?>(null)
    val session: StateFlow<UnlockedSession?> = _session.asStateFlow()

    private val main = Handler(Looper.getMainLooper())

    /** Set while a system UI (SAF picker, permission dialog) is deliberately in front of the app. */
    @Volatile private var externalFlowUntil = 0L
    @Volatile private var backgroundedAt = 0L

    fun beginExternalFlow() { externalFlowUntil = SystemClock.elapsedRealtime() + 2 * 60_000 }
    fun endExternalFlow() { externalFlowUntil = 0 }

    /**
     * Called right before a brand-new passcode/master key is created. Any leftover database or audio without
     * matching credentials is unreadable ciphertext, so it is removed rather than left orphaned.
     */
    fun prepareFreshSetup() {
        UnsaidDatabase.deleteFiles(app)
        File(app.filesDir, "audio").listFiles()?.forEach { SecureFiles.shred(it) }
    }

    fun onUnlocked(keys: SessionKeys) {
        check(Looper.myLooper() == Looper.getMainLooper())
        _session.value?.close()
        val s = UnlockedSession(app, keys)
        _session.value = s
        // Recover from interrupted recordings / failed imports: unreferenced encrypted audio is discarded.
        scope.launch { runCatching { s.journal.sweepOrphanAudio() } }
    }

    /** Immediately locks: tears down the session (keys, database, decrypted ViewModel state). Main thread. */
    fun lock() {
        val s = _session.value ?: return
        _session.value = null
        s.close()
    }

    fun onAppStopped() {
        backgroundedAt = SystemClock.elapsedRealtime()
        if (_session.value == null) return
        if (SystemClock.elapsedRealtime() < externalFlowUntil) return
        if (settings.state.value.autoLock.delayMs == 0L) lock()
    }

    fun onAppStarted() {
        if (_session.value != null && backgroundedAt != 0L) {
            val away = SystemClock.elapsedRealtime() - backgroundedAt
            if (SystemClock.elapsedRealtime() >= externalFlowUntil && settings.state.value.autoLock.shouldLock(away)) lock()
        }
        endExternalFlow()
    }

    /** FR-027: wipe journal content, then rotate the master key so residual ciphertext is unreadable. */
    suspend fun deleteAllJournalData(passcode: CharArray): UnlockResult {
        val s = _session.value ?: return UnlockResult.Unrecoverable
        val r = kotlinx.coroutines.withContext(Dispatchers.IO) {
            val r = auth.rotateMasterKey(passcode)
            if (r is UnlockResult.Success) {
                runCatching { s.journal.deleteAll() }
            }
            r
        }
        if (r !is UnlockResult.Success) return r
        kotlinx.coroutines.withContext(Dispatchers.Main) {
            _session.value = null
            s.close()
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                UnsaidDatabase.deleteFiles(app)
                File(app.filesDir, "audio").listFiles()?.forEach { SecureFiles.shred(it) }
            }
            biometric.deleteKey()
            settings.update { it.copy(biometricEnabled = false) }
            onUnlocked(r.keys)
            _session.value?.notice?.value = "All journal data was deleted."
        }
        return r
    }

    /** Full reset: data, credentials, Keystore keys and settings. App returns to first-launch state. */
    fun fullReset() {
        lock()
        UnsaidDatabase.deleteFiles(app)
        File(app.filesDir, "audio").listFiles()?.forEach { SecureFiles.shred(it) }
        auth.destroyCredentials()
        biometric.deleteKey()
        Reminders.cancel(app)
        settings.clear()
        _session.value = null
        isSetUp.value = false
    }
}
