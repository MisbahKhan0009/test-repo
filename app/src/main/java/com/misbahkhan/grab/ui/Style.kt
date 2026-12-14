package com.misbahkhan.grab.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.random.Random

/** Flat colours, no shadows, no stock widgets. */
object Style {
    val accent = Color.parseColor("#FF7A59")
    val text = Color.parseColor("#F6F1EC")
    val dim = Color.parseColor("#A8A099")
    val surface = Color.parseColor("#161413")
    val surfaceHigh = Color.parseColor("#262321")
    val onAccent = Color.parseColor("#1C0B05")

    private val fonts = HashMap<String, Typeface>()

    fun font(context: Context, weight: String = "Regular"): Typeface = fonts.getOrPut(weight) {
        Typeface.createFromAsset(context.assets, "fonts/Outfit-$weight.ttf")
    }

    fun dp(context: Context, value: Int) = (value * context.resources.displayMetrics.density).toInt()

    fun box(context: Context, color: Int, radius: Int = 16) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(context, radius).toFloat()
    }

    fun label(context: Context, value: String, size: Float = 15f, color: Int = text, weight: String = "Regular") =
        TextView(context).apply {
            text = value
            textSize = size
            setTextColor(color)
            typeface = font(context, weight)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
        }

    /** Buttons shrink a little while pressed. */
    fun pressable(view: View, onClick: () -> Unit) {
        view.isClickable = true
        view.isFocusable = true
        view.setOnClickListener { onClick() }
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(80).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
            }
            false
        }
    }

    fun icon(context: Context, res: Int, tint: Int = text, size: Int = 22) = ImageView(context).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(tint)
        layoutParams = LinearLayout.LayoutParams(dp(context, size), dp(context, size))
    }

    /** Square or round icon button, 46dp by default. */
    fun iconButton(
        context: Context, res: Int, name: String, fill: Int = Color.TRANSPARENT,
        tint: Int = text, size: Int = 46, onClick: () -> Unit,
    ) = ImageView(context).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(tint)
        contentDescription = name
        background = box(context, fill, size / 2)
        val pad = dp(context, (size - 22) / 2)
        setPadding(pad, pad, pad, pad)
        layoutParams = LinearLayout.LayoutParams(dp(context, size), dp(context, size))
        pressable(this, onClick)
    }

    /** Pill button with an optional icon. The label is the first TextView child. */
    fun pill(
        context: Context, value: String, res: Int = 0, fill: Int = surfaceHigh,
        tint: Int = text, onClick: () -> Unit,
    ): LinearLayout = row(context).apply {
        gravity = Gravity.CENTER
        background = box(context, fill, 26)
        minimumHeight = dp(context, 48)
        setPadding(dp(context, 14), 0, dp(context, 14), 0)
        if (res != 0) {
            addView(icon(context, res, tint, 19))
            (getChildAt(0).layoutParams as LinearLayout.LayoutParams).rightMargin = dp(context, 7)
        }
        addView(label(context, value, 15f, tint, "SemiBold").apply { isSingleLine = true })
        contentDescription = value
        pressable(this, onClick)
    }

    fun row(context: Context) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun column(context: Context) = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    fun weighted(width: Int = 0, height: Int = ViewGroup.LayoutParams.WRAP_CONTENT, weight: Float = 1f) =
        LinearLayout.LayoutParams(width, height, weight)

    fun fill(height: Int = ViewGroup.LayoutParams.WRAP_CONTENT) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height)

    fun gap(view: View, left: Int = 0, top: Int = 0, right: Int = 0, bottom: Int = 0) {
        val params = view.layoutParams as ViewGroup.MarginLayoutParams
        val c = view.context
        params.setMargins(dp(c, left), dp(c, top), dp(c, right), dp(c, bottom))
        view.layoutParams = params
    }
}

/** On and off switch drawn here so it matches the rest. */
class Toggle(context: Context, on: Boolean) : View(context) {
    var on = on
        set(value) {
            field = value
            invalidate()
        }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val area = RectF()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(Style.dp(context, 50), Style.dp(context, 30))

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        area.set(0f, 0f, width.toFloat(), h)
        paint.color = if (on) Style.accent else Color.parseColor("#47423E")
        canvas.drawRoundRect(area, h / 2, h / 2, paint)
        paint.color = if (on) Style.onAccent else Style.text
        canvas.drawCircle(if (on) width - h / 2 else h / 2, h / 2, h / 2 - Style.dp(context, 4), paint)
    }
}

/** Black with a soft glow from one corner and dense grain. */
class GrainBackground : Drawable() {
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val grain = Paint().apply {
        val size = 128
        val random = Random(7)
        val pixels = IntArray(size * size) { Color.argb(random.nextInt(24), 255, 255, 255) }
        val tile = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
        shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

    override fun draw(canvas: Canvas) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        if (w <= 0 || h <= 0) return
        canvas.drawColor(Color.BLACK)
        glow.shader = RadialGradient(w, 0f, maxOf(w, h) * 0.75f, 0x66FF7A59, 0x00000000, Shader.TileMode.CLAMP)
        canvas.drawRect(bounds, glow)
        canvas.drawRect(bounds, grain)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE
}
