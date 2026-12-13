package app.unsaid.data

enum class EntryType(val label: String) { TEXT("Text"), AUDIO("Voice"), UNSENT_LETTER("Unsent letter") }

/** User-selected only. Never inferred, never scored (FR-018). */
enum class Mood(val label: String) {
    OVERWHELMED("Overwhelmed"), ANGRY("Angry"), LONELY("Lonely"), ANXIOUS("Anxious"),
    EXHAUSTED("Exhausted"), NUMB("Numb"), SAD("Sad"), CALM("Calm"), GRATEFUL("Grateful"),
    HOPEFUL("Hopeful"), DONT_KNOW("I don’t know");

    companion object {
        fun fromName(n: String?): Mood? = n?.let { runCatching { valueOf(it) }.getOrNull() }
    }
}

object Audio {
    const val SAMPLE_RATE = 16_000
    const val BYTES_PER_SECOND = SAMPLE_RATE * 2 // mono, 16-bit PCM
    fun durationMs(pcmBytes: Long) = pcmBytes * 1000 / BYTES_PER_SECOND
}

const val SCHEMA_VERSION = 1
