package com.surafel.audio.desktop

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager.LayoutParams
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.roundToInt

internal object TvScreenFit {
    // The previous taskbar occupied 48dp for controls plus 3dp of padding on each edge.
    fun stripHeight(context: Context) = (54f * context.resources.displayMetrics.density / 4).roundToInt()

    fun clockStrip(context: Context, displayName: String): View {
        val height = stripHeight(context)
        return LinearLayout(context).apply {
            contentDescription = "Desktop clock strip"
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(INK)
            setPadding(height / 2, 0, height / 2, 0)
            val location = TextView(context).apply { text = displayName }
            val clock = TextClock(context)
            for (label in listOf(location, clock)) {
                label.setTextColor(LIGHT)
                label.includeFontPadding = false
                label.isSingleLine = true
                label.gravity = Gravity.CENTER_VERTICAL
                label.setTextSize(TypedValue.COMPLEX_UNIT_PX, height * .76f)
            }
            addView(location, LinearLayout.LayoutParams(0, -1, 1f))
            addView(clock, LinearLayout.LayoutParams(-2, -1))
        }
    }

    fun edgeWindow(activity: Activity) = with(activity.window) {
        WindowCompat.setDecorFitsSystemWindows(this, false)
        statusBarColor = Color.TRANSPARENT
        navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) {
            isStatusBarContrastEnforced = false
            isNavigationBarContrastEnforced = false
        }
        if (Build.VERSION.SDK_INT >= 28) attributes = attributes.apply {
            layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                else LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    fun hideBars(activity: Activity, view: View) = WindowCompat.getInsetsController(activity.window, view).run {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        hide(WindowInsetsCompat.Type.systemBars())
    }
}

/** Pixel counts are in natural device orientation, as reported by Android's window manager. */
internal data class DisplayPixels(val width: Int, val height: Int) {
    override fun toString() = "${width}x${height}"

    fun forTv(): DisplayPixels {
        val unit = (minOf(width, height) / 9.0).roundToInt()
        return if (width < height) DisplayPixels(unit * 9, unit * 16) else DisplayPixels(unit * 16, unit * 9)
    }

    companion object {
        fun parse(value: String): DisplayPixels? {
            val parts = value.split('x')
            if (parts.size != 2) return null
            val w = parts[0].toIntOrNull() ?: return null
            val h = parts[1].toIntOrNull() ?: return null
            return if (w in 200..16384 && h in 200..16384) DisplayPixels(w, h) else null
        }
    }
}
