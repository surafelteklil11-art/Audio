package com.surafel.audio

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.sin

internal object AgentDesign {
    val ink = Color.rgb(8, 12, 20)
    val surface = Color.rgb(18, 25, 39)
    val accent = Color.rgb(108, 181, 255)
    val secondary = Color.rgb(155, 172, 196)
    fun dp(c: Context, n: Int) = (n * c.resources.displayMetrics.density).toInt()
    fun bg(c: Context, color: Int, radius: Int = 20, stroke: Int = Color.rgb(35, 49, 69)) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(c, radius).toFloat()
            setStroke(dp(c, 1), stroke)
        }
    fun text(c: Context, value: String, size: Float = 15f, color: Int = Color.WHITE, bold: Boolean = false) =
        TextView(c).apply {
            text = value; textSize = size; setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
    fun button(c: Context, value: String, primary: Boolean = false, click: () -> Unit) =
        text(c, value, 15f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            background = bg(c, if (primary) Color.rgb(34, 89, 184) else surface, 18)
            minHeight = dp(c, 52); setPadding(dp(c, 14), dp(c, 10), dp(c, 14), dp(c, 10))
            isClickable = true; isFocusable = true
            setOnClickListener { click() }
        }
    fun column(c: Context) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(c, 20), dp(c, 14), dp(c, 20), dp(c, 28))
        setBackgroundColor(ink)
    }
    fun add(parent: LinearLayout, view: View, height: Int = -2, gap: Int = 12) {
        parent.addView(view, LinearLayout.LayoutParams(-1, if (height < 0) height else dp(parent.context, height)).apply {
            topMargin = dp(parent.context, gap)
        })
    }
}

internal class AgentOrb(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var phase = 0f
    private var energy = 0f
    var active = false
        set(value) { field = value; invalidate() }
    private val animator = ValueAnimator.ofFloat(0f, 6.283185f).apply {
        duration = 3200L; repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { phase = it.animatedValue as Float; invalidate() }
    }
    fun level(rms: Float) { energy = ((rms + 2f) / 12f).coerceIn(0f, 1f); invalidate() }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); animator.start() }
    override fun onDetachedFromWindow() { animator.cancel(); super.onDetachedFromWindow() }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val x = width / 2f; val y = height / 2f
        val radius = minOf(width, height) * .31f
        if (radius <= 0f) return
        val glow = if (active) Color.rgb(34, 120, 245) else Color.rgb(49, 65, 114)
        paint.shader = RadialGradient(x, y, radius * 1.6f, intArrayOf(glow, Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
        canvas.drawCircle(x, y, radius * 1.6f, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = resources.displayMetrics.density
        for (i in 0..2) {
            paint.color = Color.argb(70 + i * 20, 115, 170, 255)
            canvas.drawCircle(x, y, radius * (1.08f + .14f * i) + (if(active) energy * radius * .10f else 0f), paint)
        }
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(x - radius * .25f, y - radius * .38f, radius * 1.5f,
            intArrayOf(Color.rgb(142, 219, 255), glow, Color.rgb(24, 17, 65)), floatArrayOf(0f, .48f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(x, y, radius, paint)
        paint.shader = null; paint.color = Color.WHITE
        for (i in 0..12) {
            val h = radius * (.12f + (if (active) .22f + energy * .7f else .12f) *
                kotlin.math.abs(sin(phase + i * .72f)))
            val cx = x + (i - 6) * radius * .105f
            canvas.drawRoundRect(cx - radius * .022f, y-h/2f, cx+radius*.022f, y+h/2f, radius*.03f, radius*.03f, paint)
        }
    }
}
