package com.surafel.audio.desktop

import androidx.activity.ComponentActivity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.roundToInt

internal const val INK = 0xff101b23.toInt()
internal const val PANEL = 0xff1c3039.toInt()
internal const val EDGE = 0xff38515a.toInt()
internal const val MUTED = 0xffb3c9cb.toInt()
internal const val MINT = 0xffabf6ce.toInt()
internal const val LIGHT = 0xfff2f8ed.toInt()

abstract class DesktopPage : ComponentActivity() {
    internal fun dp(n: Int) = (n * resources.displayMetrics.density).roundToInt()
    internal fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    internal fun row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    internal fun shape(color: Int, border: Int = color, radius: Int = 14) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        setStroke(dp(1), border)
    }
    internal fun text(value: String, size: Int, color: Int = LIGHT, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    internal fun action(title: String, primary: Boolean = false, click: () -> Unit) =
        text(title, 14, if (primary) INK else LIGHT, true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(48)
            isFocusable = true
            setPadding(dp(14), dp(5), dp(14), dp(5))
            background = focusSurface(if (primary) MINT else PANEL, if (primary) MINT else EDGE)
            setOnClickListener { click() }
        }

    internal fun focusSurface(base: Int, outline: Int): RippleDrawable {
        val layers = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), shape(base, MINT))
            addState(intArrayOf(android.R.attr.state_hovered), shape(base, LIGHT))
            addState(intArrayOf(), shape(base, outline))
        }
        return RippleDrawable(ColorStateList.valueOf(0x447de3bb), layers, null)
    }

    internal fun LinearLayout.block(child: View, top: Int = 0) {
        addView(child, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) })
    }

    internal fun LinearLayout.grow(child: View) {
        val vertical = orientation == LinearLayout.VERTICAL
        addView(child, LinearLayout.LayoutParams(if (vertical) -1 else 0, if (vertical) 0 else -2, 1f))
    }

    private var immersiveSurface: View? = null

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) immersiveSurface?.let { TvScreenFit.hideBars(this, it) }
    }

    internal fun surface(child: ViewGroup, immersive: Boolean = false) {
        if (immersive) {
            immersiveSurface = child
            TvScreenFit.edgeWindow(this)
        }
        child.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xff10202b.toInt(), INK, 0xff123c39.toInt()))
        setContentView(child)
        ViewCompat.setOnApplyWindowInsetsListener(child) { view, insets ->
            if (immersive) {
                // Transient system bars overlay the workspace. Reserve space only for a real keyboard.
                val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
                val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
                view.setPadding(maxOf(cutout.left, ime.left), 0, maxOf(cutout.right, ime.right), ime.bottom)
            } else {
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            }
            insets
        }
        if (immersive) TvScreenFit.hideBars(this, child)
        ViewCompat.requestApplyInsets(child)
    }

    internal fun message(value: String) = Toast.makeText(this, value, Toast.LENGTH_LONG).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
    }
}
