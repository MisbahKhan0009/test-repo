package com.misbahkhan.grab.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.random.Random

/** Flat colours, no shadows, no stock widgets. */
object Style {
    val accent = Color.parseColor("#FF7A59")
    val text = Color.parseColor("#F4EFEA")
    val dim = Color.parseColor("#948D87")
    val surface = Color.parseColor("#1A1817")
    val surfaceHigh = Color.parseColor("#2A2725")

    fun dp(context: Context, value: Int) = (value * context.resources.displayMetrics.density).toInt()

    fun box(context: Context, color: Int, radius: Int = 14) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(context, radius).toFloat()
    }

    fun label(context: Context, value: String, size: Float = 14f, color: Int = text) = TextView(context).apply {
        this.text = value
        textSize = size
        setTextColor(color)
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
    }

    fun button(context: Context, value: String, filled: Boolean = false, onClick: () -> Unit) =
        TextView(context).apply {
            text = value
            textSize = 14f
            gravity = Gravity.CENTER
            isSingleLine = true
            setTextColor(if (filled) Color.BLACK else Style.text)
            background = box(context, if (filled) accent else surfaceHigh)
            minHeight = dp(context, 44)
            minWidth = dp(context, 44)
            setPadding(dp(context, 12), 0, dp(context, 12), 0)
            setOnClickListener { onClick() }
        }

    fun row(context: Context) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun column(context: Context) = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    fun weighted(width: Int = 0, height: Int = ViewGroup.LayoutParams.WRAP_CONTENT, weight: Float = 1f) =
        LinearLayout.LayoutParams(width, height, weight)

    fun gap(view: View, left: Int = 0, top: Int = 0, right: Int = 0, bottom: Int = 0) {
        val params = view.layoutParams as ViewGroup.MarginLayoutParams
        val c = view.context
        params.setMargins(dp(c, left), dp(c, top), dp(c, right), dp(c, bottom))
        view.layoutParams = params
    }
}

/** Black with a soft glow from one corner and dense grain. */
class GrainBackground : Drawable() {
    private val corner = Random.nextInt(4)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val grain = Paint().apply {
        val size = 128
        val pixels = IntArray(size * size) { Color.argb(Random.nextInt(22), 255, 255, 255) }
        val tile = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
        shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

    override fun draw(canvas: Canvas) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        if (w <= 0 || h <= 0) return
        canvas.drawColor(Color.BLACK)
        val x = if (corner % 2 == 0) 0f else w
        val y = if (corner < 2) 0f else h
        glow.shader = RadialGradient(x, y, maxOf(w, h) * 0.7f, 0x55FF7A59, 0x00000000, Shader.TileMode.CLAMP)
        canvas.drawRect(bounds, glow)
        canvas.drawRect(bounds, grain)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE
}
