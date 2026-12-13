package app.unsaid.ui.theme

import androidx.compose.ui.graphics.Color

/** Signature gradients (SRS 5.3). Stops are exactly those specified. */
enum class SignatureGradient(val stops: List<Color>) {
    /** Primary brand gradient. */
    EmeraldVeil(listOf(Color(0xFF080D0B), Color(0xFF123B2B), Color(0xFF167D55), Color(0xFF75F0B5))),
    /** Home ambient gradient. */
    DeepCanopy(listOf(Color(0xFF080D0B), Color(0xFF101E17), Color(0xFF234D37), Color(0xFF38C98A))),
    /** Recording gradient. */
    DarkTide(listOf(Color(0xFF080D0B), Color(0xFF102B24), Color(0xFF176C63), Color(0xFF65D9C0))),
    /** Reflection gradient. */
    Mosslight(listOf(Color(0xFF080D0B), Color(0xFF18231C), Color(0xFF354B38), Color(0xFFB0C8A0))),
}
