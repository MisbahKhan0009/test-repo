package app.unsaid.ui.theme

import android.graphics.Bitmap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Deterministic procedural grain: a monochrome speckle tile (half light, half dark specks with random
 * strength), generated once from a fixed seed. No assets, no network. 512px keeps repetition imperceptible.
 */
object Grain {
    private var cached: androidx.compose.ui.graphics.ImageBitmap? = null

    fun tile(): androidx.compose.ui.graphics.ImageBitmap = cached ?: run {
        val size = 512
        val px = IntArray(size * size)
        var s = 0x2545F491L
        for (i in px.indices) {
            s = s xor (s shl 13); s = s xor (s ushr 7); s = s xor (s shl 17) // xorshift: deterministic
            val r = (s and 0xFFFF).toInt()
            val a = (r and 0xFF)
            val light = (r shr 8) and 1 == 1
            px[i] = (a shl 24) or (if (light) 0xFFFFFF else 0x000000)
        }
        Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888).asImageBitmap().also { cached = it }
    }
}

/** Fine grain overlay for hero/ambient surfaces only. [intensity] ≈ 0.10–0.15 is the target (SRS 5.4). */
fun DrawScope.drawGrain(intensity: Float) {
    drawRect(brush = ShaderBrush(ImageShader(Grain.tile(), TileMode.Repeated, TileMode.Repeated)), alpha = intensity, style = Fill)
}

/**
 * Layered, asymmetrical ambient gradient: a slanted base sweep of the four signature stops, softened by three
 * large offset light-pools that drift slowly, then grain. A bottom-weighted scrim keeps text readable.
 */
@Composable
fun AmbientBackground(
    gradient: SignatureGradient,
    modifier: Modifier = Modifier,
    grain: Float = 0.12f,
    strength: Float = 1f,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val reduce = LocalReduceMotion.current
    val base = U.colors.background
    val phase = if (reduce) 0f else {
        val t = rememberInfiniteTransition(label = "ambient")
        t.animateFloat(
            0f, 1f, infiniteRepeatable(tween(60_000, easing = LinearEasing), RepeatMode.Restart), label = "phase",
        ).value
    }
    val stops = gradient.stops
    Box(modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height; val m = max(w, h)
            drawRect(base)
            // slanted base sweep (not a centred radial)
            drawRect(
                Brush.linearGradient(
                    0f to stops[0], 0.42f to stops[1].copy(alpha = 1f), 0.78f to stops[2].copy(alpha = 0.55f * strength), 1f to stops[3].copy(alpha = 0.30f * strength),
                    start = Offset(w * 0.15f, 0f), end = Offset(w * 0.95f, h * 1.05f),
                ),
            )
            val a = (phase * 2 * Math.PI).toFloat()
            fun pool(cx: Float, cy: Float, r: Float, c: Color, alpha: Float) = drawCircle(
                Brush.radialGradient(listOf(c.copy(alpha = alpha * strength), Color.Transparent), Offset(cx, cy), r), r, Offset(cx, cy),
            )
            pool(w * (0.82f + 0.05f * sin(a)), h * (0.78f + 0.04f * cos(a)), m * 0.62f, stops[3], 0.34f)
            pool(w * (0.10f + 0.06f * cos(a + 1f)), h * (0.88f + 0.03f * sin(a)), m * 0.5f, stops[2], 0.42f)
            pool(w * (0.62f + 0.05f * sin(a + 2f)), h * (0.30f + 0.04f * cos(a + 2f)), m * 0.45f, stops[1], 0.55f)
            // keep the upper content area calm and legible
            drawRect(Brush.verticalGradient(0f to base.copy(alpha = 0.55f), 0.5f to Color.Transparent, 1f to Color.Transparent))
            if (grain > 0f) drawGrain(grain)
        }
        content()
    }
}
