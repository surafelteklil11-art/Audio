package com.surafel.audio

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.Toast
import java.util.ArrayDeque
import java.util.Locale

class VoiceAgentService : AccessibilityService() {
    companion object {
        internal var current: VoiceAgentService? = null
            private set
    }

    private val handler = Handler(Looper.getMainLooper())
    private val wm by lazy { getSystemService(WINDOW_SERVICE) as WindowManager }
    private val prefs by lazy { getSharedPreferences(AgentPreferences.FILE, MODE_PRIVATE) }
    private var overlay: Button? = null
    private var busy = false
    internal val overlayReady: Boolean get() = overlay != null && enabled()
    private fun enabled() = prefs.getBoolean(AgentPreferences.ENABLED, false)
    private fun unlocked() = !(getSystemService(KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked

    override fun onServiceConnected() {
        super.onServiceConnected()
        current = this
        refresh()
    }

    internal fun refresh() {
        if (!enabled()) {
            removeOverlay()
            return
        }
        if (overlay != null) return
        val button = Button(this).apply {
            text = "🎙"
            textSize = 20f
            contentDescription = "Audio AI Agent microphone"
            setOnClickListener {
                if (busy || !enabled() || !unlocked()) return@setOnClickListener
                val target = rootInActiveWindow?.packageName?.toString()
                busy = true
                try {
                    startActivity(Intent(this@VoiceAgentService, AgentCommandActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        .putExtra("target", target))
                } catch (_: RuntimeException) {
                    busy = false
                    report("Unable to open voice control.")
                }
            }
        }
        val size = (56 * resources.displayMetrics.density).toInt()
        val params = WindowManager.LayoutParams(size, size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        try {
            wm.addView(button, params)
            overlay = button
        } catch (_: RuntimeException) {
            report("Floating voice control could not start.")
        }
    }

    internal fun stopAgent() {
        prefs.edit().putBoolean(AgentPreferences.ENABLED, false).apply()
        handler.removeCallbacksAndMessages(null)
        busy = false
        removeOverlay()
        disableSelf()
    }

    private fun removeOverlay() {
        overlay?.let { runCatching { wm.removeView(it) } }
        overlay = null
    }

    internal fun commandClosed() { busy = false }

    internal fun enqueue(action: VoiceCommand, target: String?) {
        // The command activity closes before another app is touched.
        handler.postDelayed({ execute(action, target, 0) }, 450)
    }

    private fun execute(action: VoiceCommand, target: String?, attempt: Int) {
        if (!overlayReady || !unlocked()) {
            busy = false
            return
        }
        if (action == VoiceCommand.Stop) {
            stopAgent()
            report("Agent off")
            return
        }
        if (action == VoiceCommand.Home || action is VoiceCommand.Open) {
            val ok = if (action == VoiceCommand.Home) performGlobalAction(GLOBAL_ACTION_HOME)
                     else openApp((action as VoiceCommand.Open).label)
            busy = false
            report(if (ok) "Command requested" else "Unable to complete command")
            return
        }
        val root = rootInActiveWindow
        if (target == null || root == null || root.packageName?.toString() != target) {
            if (attempt < 6) handler.postDelayed({ execute(action, target, attempt + 1) }, 250)
            else { busy = false; report("Original screen unavailable; no action taken") }
            return
        }
        val ok = when (action) {
            VoiceCommand.Back -> performGlobalAction(GLOBAL_ACTION_BACK)
            is VoiceCommand.Scroll -> if (allowedScreen(target)) scroll(root, action.forward) else false
            is VoiceCommand.Media -> if (allowedScreen(target)) clickMedia(root, action.labels) else false
            else -> false
        }
        busy = false
        report(if (ok) "Action requested" else "Supported control not found; no action taken")
    }

    private fun allowedScreen(name: String): Boolean {
        val n = name.lowercase(Locale.ROOT)
        return !n.startsWith("com.android.settings") &&
            !n.startsWith("com.android.systemui") &&
            !n.startsWith("com.google.android.permissioncontroller") &&
            !n.startsWith("com.android.permissioncontroller") &&
            !n.contains("packageinstaller") && !n.contains("bank") &&
            !n.contains("wallet") && !n.contains("payment")
    }

    private fun nodes(root: AccessibilityNodeInfo): Sequence<AccessibilityNodeInfo> = sequence {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited++ < 350) {
            val node = queue.removeFirst()
            if (node.isPassword) continue
            yield(node)
            for (i in 0 until node.childCount.coerceAtMost(80)) node.getChild(i)?.let { queue.add(it) }
        }
    }

    private fun scroll(root: AccessibilityNodeInfo, forward: Boolean): Boolean {
        val id = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        return nodes(root).any { it.isVisibleToUser && it.isEnabled && it.isScrollable && it.performAction(id) }
    }

    private fun clickMedia(root: AccessibilityNodeInfo, labels: Set<String>): Boolean {
        // Only exact media controls in recognized media apps, not arbitrary buttons.
        val mediaApps = setOf(packageName, "com.google.android.youtube", "com.google.android.apps.youtube.music",
            "com.spotify.music", "org.videolan.vlc", "com.google.android.videos")
        if (root.packageName?.toString() !in mediaApps) return false
        val matches = nodes(root).filter { node ->
            node.isVisibleToUser && node.isEnabled && !node.isEditable && node.isClickable &&
                listOf(node.text, node.contentDescription).any {
                    it?.toString()?.trim()?.lowercase(Locale.ROOT) in labels
                }
        }.take(2).toList()
        return matches.size == 1 && matches[0].performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun openApp(label: String): Boolean {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val candidates = packageManager.queryIntentActivities(launcher, 0).filter {
            it.loadLabel(packageManager).toString().trim().lowercase(Locale.ROOT) == label
        }
        if (candidates.size != 1) return false
        val info = candidates.single().activityInfo
        return runCatching {
            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(info.packageName, info.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
    }

    private fun report(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() {
        handler.removeCallbacksAndMessages(null)
        busy = false
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        removeOverlay()
        busy = false
        if (current === this) current = null
        super.onDestroy()
    }
}
