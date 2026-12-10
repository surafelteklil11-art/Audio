package com.surafel.audio.desktop

import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors
import kotlin.math.min

class DesktopControllerActivity : DesktopPage(), DisplayManager.DisplayListener {
    private var id = Display.INVALID_DISPLAY
    private var apps: List<DeskApp> = emptyList()
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var status: TextView
    private lateinit var enable: View
    private lateinit var pad: TouchSurface
    private lateinit var appsButton: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        id = intent.getIntExtra(DesktopRoutes.TARGET, Display.INVALID_DISPLAY)
        if (!valid()) { finish(); return }
        val outer = FrameLayout(this)
        val scroll = ScrollView(this)
        outer.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        val body = column().apply { setPadding(dp(18), dp(16), dp(18), dp(22)) }
        scroll.addView(body)
        body.block(action("‹  Displays") { finish() })
        body.block(text("Phone controls", 29, LIGHT, true), 14)
        body.block(text(DesktopRoutes.display(this, id)?.name.orEmpty(), 16, MINT), 3)
        body.block(action("Show TV desktop", true) { openDesk(null) }, 14)
        appsButton = action("Open an app on TV") {
            val choices = apps.toList()
            AlertDialog.Builder(this).setTitle("Open on TV")
                .setItems(choices.map { it.title }.toTypedArray()) { _, i -> openDesk(choices[i]) }
                .setNegativeButton("Cancel", null).show()
        }.apply { isEnabled = false }
        body.block(appsButton, 8)
        status = text("", 14, MUTED)
        body.block(status, 16)
        pad = TouchSurface()
        body.addView(pad, LinearLayout.LayoutParams(-1, dp(200)).apply { topMargin = dp(8) })
        enable = action("Enable TV touchpad") {
            try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            catch (_: ActivityNotFoundException) { message("Open Accessibility in Android Settings.") }
            catch (_: SecurityException) { message("Open Accessibility in Android Settings.") }
        }
        body.block(enable, 8)
        surface(outer)
        val catalog = DesktopCatalog(applicationContext)
        worker.execute {
            val installed = catalog.installed()
            runOnUiThread {
                if (!isFinishing && !isDestroyed) { apps = installed; appsButton.isEnabled = true }
            }
        }
    }

    private fun valid() = id > Display.DEFAULT_DISPLAY && DesktopSessions.get(id) != null && DesktopRoutes.display(this, id) != null

    private fun openDesk(app: DeskApp?) {
        if (!valid()) { finish(); return }
        val request = DesktopRoutes.workspaceIntent(this, id, app?.component)
        DesktopRoutes.start(this, id, request)?.let(::message)
    }

    private fun refresh() {
        if (!valid()) { finish(); return }
        if (!::pad.isInitialized) return
        val available = Build.VERSION.SDK_INT >= 30
        val enabled = available && DesktopTouchService.connected != null
        pad.visibility = if (enabled) View.VISIBLE else View.GONE
        enable.visibility = if (available && !enabled) View.VISIBLE else View.GONE
        status.text = when {
            enabled -> "Touch the matching spot on the pad to tap the TV. Draw a swipe to scroll, or hold then release for a long press."
            available -> "Use a connected mouse and keyboard, or enable Audio Desktop TV touchpad in Accessibility to send taps and swipes from this phone."
            else -> "Use a connected keyboard and mouse to control apps on this display."
        }
        pad.invalidate()
    }

    override fun onStart() {
        super.onStart()
        getSystemService(DisplayManager::class.java).registerDisplayListener(this, null)
        DesktopSessions.watch(sessionChanged)
        refresh()
    }

    private val sessionChanged: () -> Unit = { window.decorView.post { if (!isDestroyed) refresh() } }

    override fun onStop() {
        DesktopSessions.unwatch(sessionChanged)
        getSystemService(DisplayManager::class.java).unregisterDisplayListener(this)
        super.onStop()
    }
    override fun onResume() { super.onResume(); refresh() }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && ::pad.isInitialized) refresh()
    }
    override fun onDisplayAdded(displayId: Int) = Unit
    override fun onDisplayRemoved(displayId: Int) { if (displayId == id) finish() }
    override fun onDisplayChanged(displayId: Int) { if (displayId == id) refresh() }
    override fun onDestroy() { worker.shutdownNow(); super.onDestroy() }

    private inner class TouchSurface : View(this@DesktopControllerActivity) {
        private val frame = RectF()
        private val point = PointF()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var path: Path? = null
        private var downAt = 0L
        private var tvWidth = 0
        private var tvHeight = 0

        init {
            contentDescription = "TV touch surface"
            isClickable = true
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            // View.id is unrelated to the selected Android display.
            val display = DesktopRoutes.display(this@DesktopControllerActivity, this@DesktopControllerActivity.id) ?: return
            val size = DesktopRoutes.physicalSize(display)
            tvWidth = size.x
            tvHeight = size.y
            if (tvWidth < 1 || tvHeight < 1) return
            val scale = min(width.toFloat() / tvWidth, height.toFloat() / tvHeight)
            val w = tvWidth * scale
            val h = tvHeight * scale
            frame.set((width-w)/2, (height-h)/2, (width+w)/2, (height+h)/2)
            paint.style = Paint.Style.FILL
            paint.color = PANEL
            canvas.drawRoundRect(frame, dp(10).toFloat(), dp(10).toFloat(), paint)
            paint.color = EDGE
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(1).toFloat()
            canvas.drawRoundRect(frame, dp(10).toFloat(), dp(10).toFloat(), paint)
            for (i in 1..2) {
                val x = frame.left + frame.width() * i / 3
                val y = frame.top + frame.height() * i / 3
                canvas.drawLine(x, frame.top, x, frame.bottom, paint)
                canvas.drawLine(frame.left, y, frame.right, y, paint)
            }
            if (path != null) {
                paint.color = MINT
                paint.style = Paint.Style.FILL
                canvas.drawCircle(point.x, point.y, dp(6).toFloat(), paint)
            }
        }

        private fun addPoint(x: Float, y: Float, first: Boolean) {
            point.set(x.coerceIn(frame.left, frame.right), y.coerceIn(frame.top, frame.bottom))
            val tx = (point.x - frame.left) / frame.width() * (tvWidth-1)
            val ty = (point.y - frame.top) / frame.height() * (tvHeight-1)
            if (first) path?.moveTo(tx, ty) else path?.lineTo(tx, ty)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (!frame.contains(event.x, event.y)) return false
                    parent.requestDisallowInterceptTouchEvent(true)
                    downAt = event.eventTime
                    path = Path()
                    addPoint(event.x, event.y, true)
                }
                MotionEvent.ACTION_MOVE -> if (path != null) {
                    for (i in 0 until event.historySize) addPoint(event.getHistoricalX(i), event.getHistoricalY(i), false)
                    addPoint(event.x, event.y, false)
                }
                MotionEvent.ACTION_UP -> {
                    val drawing = path ?: return false
                    addPoint(event.x, event.y, false)
                    val sent = DesktopTouchService.connected?.send(this@DesktopControllerActivity,
                        this@DesktopControllerActivity.id, drawing, event.eventTime - downAt) == true
                    if (!sent) message("Android could not send the gesture to this display.")
                    path = null
                    parent.requestDisallowInterceptTouchEvent(false)
                    performClick()
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                    path = null
                    parent.requestDisallowInterceptTouchEvent(false)
                }
            }
            invalidate()
            return true
        }
        override fun performClick(): Boolean { super.performClick(); return true }
    }
}
