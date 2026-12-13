package app.unsaid.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp

val LocalUnsaidColors = staticCompositionLocalOf { UnsaidColors.nocturne }
/** True when motion should be minimal (user preference OR system animations disabled). */
val LocalReduceMotion = staticCompositionLocalOf { false }

object U {
    val colors: UnsaidColors @Composable get() = LocalUnsaidColors.current
}

@Composable
fun UnsaidTheme(neutral: Boolean = false, reduceMotion: Boolean = false, content: @Composable () -> Unit) {
    val c = if (neutral) UnsaidColors.neutral else UnsaidColors.nocturne
    // Explicit palette. Dynamic color (Material You) is intentionally never used.
    val scheme = darkColorScheme(
        primary = c.primary, onPrimary = c.onPrimary, primaryContainer = c.surfaceVariant, onPrimaryContainer = c.textPrimary,
        secondary = c.primaryGlow, onSecondary = c.onPrimary, background = c.background, onBackground = c.textPrimary,
        surface = c.surface, onSurface = c.textPrimary, surfaceVariant = c.surfaceVariant, onSurfaceVariant = c.textSecondary,
        outline = c.border, outlineVariant = c.border, error = c.error, onError = c.onPrimary,
        surfaceContainer = c.surface, surfaceContainerHigh = c.surfaceVariant, surfaceContainerHighest = c.surfaceVariant,
        surfaceContainerLow = c.surface, surfaceContainerLowest = c.background, scrim = c.background,
    )
    CompositionLocalProvider(LocalUnsaidColors provides c, LocalReduceMotion provides reduceMotion) {
        MaterialTheme(
            colorScheme = scheme, typography = UnsaidTypography,
            shapes = Shapes(
                extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp),
                large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(28.dp),
            ),
            content = content,
        )
    }
}
