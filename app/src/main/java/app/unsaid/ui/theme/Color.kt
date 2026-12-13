package app.unsaid.ui.theme

import androidx.compose.ui.graphics.Color

/** Nocturne design tokens (SRS 5.2). Exact values; Dynamic Color is never used. */
object Nocturne {
    val background = Color(0xFF080D0B)      // Black Forest
    val surface = Color(0xFF111B16)         // Deep Moss
    val surfaceVariant = Color(0xFF193529)  // Forest
    val primary = Color(0xFF38C98A)         // Jade
    val primaryGlow = Color(0xFF75F0B5)     // Mint Glow
    val textPrimary = Color(0xFFF0F5F1)
    val textSecondary = Color(0xFFA2B8AA)   // Sage Mist
    val border = Color(0xFF26372D)
    val error = Color(0xFFFF7B83)
    val recording = Color(0xFF65D9C0)
    val onPrimary = Color(0xFF04140D)
}

/** Alternative low-chroma dark theme (AppSettings.selectedTheme = DARK_NEUTRAL). */
object DarkNeutral {
    val background = Color(0xFF0C0C0D)
    val surface = Color(0xFF161618)
    val surfaceVariant = Color(0xFF242427)
    val primary = Color(0xFFB9C7BF)
    val primaryGlow = Color(0xFFDDE8E1)
    val textPrimary = Color(0xFFF1F1F2)
    val textSecondary = Color(0xFFA7A9AD)
    val border = Color(0xFF2B2B2E)
    val error = Color(0xFFFF7B83)
    val recording = Color(0xFF9FD3C7)
    val onPrimary = Color(0xFF0C0C0D)
}

/** Resolved token set for the active theme. */
data class UnsaidColors(
    val background: Color, val surface: Color, val surfaceVariant: Color, val primary: Color, val primaryGlow: Color,
    val textPrimary: Color, val textSecondary: Color, val border: Color, val error: Color, val recording: Color, val onPrimary: Color,
) {
    companion object {
        val nocturne = with(Nocturne) {
            UnsaidColors(background, surface, surfaceVariant, primary, primaryGlow, textPrimary, textSecondary, border, error, recording, onPrimary)
        }
        val neutral = with(DarkNeutral) {
            UnsaidColors(background, surface, surfaceVariant, primary, primaryGlow, textPrimary, textSecondary, border, error, recording, onPrimary)
        }
    }
}
