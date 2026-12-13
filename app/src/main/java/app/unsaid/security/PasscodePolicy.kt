package app.unsaid.security

/** Basic weak-PIN policy and length rules (FR-002). */
object PasscodePolicy {
    const val DEFAULT_LENGTH = 6
    const val MIN_LENGTH = 4
    const val MAX_LENGTH = 12

    enum class Problem { TOO_SHORT, TOO_LONG, NOT_DIGITS, ALL_SAME, SEQUENTIAL }

    fun validate(p: CharArray): Problem? {
        if (p.size < MIN_LENGTH) return Problem.TOO_SHORT
        if (p.size > MAX_LENGTH) return Problem.TOO_LONG
        if (p.any { it !in '0'..'9' }) return Problem.NOT_DIGITS
        if (p.all { it == p[0] }) return Problem.ALL_SAME
        val d = IntArray(p.size - 1) { p[it + 1] - p[it] }
        if (d.all { it == 1 } || d.all { it == -1 }) return Problem.SEQUENTIAL
        return null
    }

    fun message(p: Problem) = when (p) {
        Problem.TOO_SHORT -> "Use at least $MIN_LENGTH digits."
        Problem.TOO_LONG -> "Use at most $MAX_LENGTH digits."
        Problem.NOT_DIGITS -> "Use digits only."
        Problem.ALL_SAME -> "That one is easy to guess. Try mixing the digits."
        Problem.SEQUENTIAL -> "That one is easy to guess. Try a less predictable pattern."
    }
}
