package app.unsaid.security

/** Escalating delay after repeated wrong passcodes (FR-009). Pure and unit-testable. */
object Throttle {
    const val FREE_ATTEMPTS = 4
    private const val S = 1000L

    fun delayMsFor(failedAttempts: Int): Long = when {
        failedAttempts <= FREE_ATTEMPTS -> 0
        failedAttempts == 5 -> 30 * S
        failedAttempts == 6 -> 60 * S
        failedAttempts == 7 -> 5 * 60 * S
        failedAttempts == 8 -> 15 * 60 * S
        else -> 60 * 60 * S
    }

    fun maxDelayMs() = delayMsFor(Int.MAX_VALUE)

    /** Remaining lockout. Clamped so that a clock moved far backwards cannot extend it beyond the policy maximum. */
    fun remainingMs(lockedUntil: Long, now: Long): Long = (lockedUntil - now).coerceIn(0, maxDelayMs())
}

/** Auto-lock preference (FR-006). */
enum class AutoLockPolicy(val delayMs: Long, val label: String) {
    IMMEDIATE(0, "Immediately"),
    THIRTY_SECONDS(30_000, "After 30 seconds"),
    ONE_MINUTE(60_000, "After 1 minute"),
    FIVE_MINUTES(5 * 60_000, "After 5 minutes");

    /** [awayMs] is how long the app has been in the background. */
    fun shouldLock(awayMs: Long) = awayMs >= delayMs
}
