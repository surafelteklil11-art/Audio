package com.surafel.audio.desktop

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.os.Build
import android.view.Display
import android.view.accessibility.AccessibilityEvent

/** Accepts input only from the visible phone controller for its live external desktop. */
class DesktopTouchService : AccessibilityService() {
    internal companion object {
        var connected: DesktopTouchService? = null
            private set
    }
    override fun onServiceConnected() { super.onServiceConnected(); connected = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
    override fun onUnbind(intent: Intent?): Boolean {
        if (connected === this) connected = null
        return super.onUnbind(intent)
    }
    override fun onDestroy() {
        if (connected === this) connected = null
        super.onDestroy()
    }

    internal fun send(owner: DesktopControllerActivity, id: Int, path: Path, duration: Long): Boolean {
        if (Build.VERSION.SDK_INT < 30 || id == Display.DEFAULT_DISPLAY || !owner.hasWindowFocus() ||
            owner.isFinishing || owner.intent.getIntExtra(DesktopRoutes.TARGET, -1) != id ||
            DesktopSessions.get(id) == null || DesktopRoutes.display(owner, id) == null) return false
        val stroke = GestureDescription.StrokeDescription(path, 0, duration.coerceIn(45, 2500))
        return try {
            val gesture = GestureDescription.Builder().setDisplayId(id).addStroke(stroke).build()
            dispatchGesture(gesture, null, null)
        } catch (_: IllegalArgumentException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}
