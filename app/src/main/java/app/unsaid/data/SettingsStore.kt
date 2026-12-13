package app.unsaid.data

import android.content.Context
import app.unsaid.security.AutoLockPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeChoice(val label: String) { NOCTURNE("Nocturne"), DARK_NEUTRAL("Dark neutral") }

/**
 * Non-sensitive preferences (SRS 4.5 AppSettings). Contains nothing that reveals journal content.
 * Reminder fields are persisted; see ReminderScheduler.
 */
data class AppSettings(
    val autoLock: AutoLockPolicy = AutoLockPolicy.IMMEDIATE,
    val biometricEnabled: Boolean = false,
    val theme: ThemeChoice = ThemeChoice.NOCTURNE,
    val reduceMotion: Boolean = false,
    val remindersEnabled: Boolean = false,
    val reminderHour: Int = 20,
    val reminderMinute: Int = 0,
    val onboardingSeen: Boolean = false,
)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("unsaid_settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<AppSettings> = _state.asStateFlow()

    private fun read() = AppSettings(
        autoLock = runCatching { AutoLockPolicy.valueOf(prefs.getString("autoLock", "")!!) }.getOrDefault(AutoLockPolicy.IMMEDIATE),
        biometricEnabled = prefs.getBoolean("biometric", false),
        theme = runCatching { ThemeChoice.valueOf(prefs.getString("theme", "")!!) }.getOrDefault(ThemeChoice.NOCTURNE),
        reduceMotion = prefs.getBoolean("reduceMotion", false),
        remindersEnabled = prefs.getBoolean("reminders", false),
        reminderHour = prefs.getInt("remHour", 20),
        reminderMinute = prefs.getInt("remMin", 0),
        onboardingSeen = prefs.getBoolean("onboarded", false),
    )

    fun update(f: (AppSettings) -> AppSettings) {
        val n = f(_state.value)
        prefs.edit()
            .putString("autoLock", n.autoLock.name).putBoolean("biometric", n.biometricEnabled)
            .putString("theme", n.theme.name).putBoolean("reduceMotion", n.reduceMotion)
            .putBoolean("reminders", n.remindersEnabled).putInt("remHour", n.reminderHour).putInt("remMin", n.reminderMinute)
            .putBoolean("onboarded", n.onboardingSeen).apply()
        _state.value = n
    }

    fun clear() { prefs.edit().clear().apply(); _state.value = read() }
}
