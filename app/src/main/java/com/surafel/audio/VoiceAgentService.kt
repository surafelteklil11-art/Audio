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
import android.widget.TextView
import android.graphics.Color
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
    private var overlay: TextView? = null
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
        val button = TextView(this).apply {
            text = "✦"
            textSize = 27f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = AgentDesign.bg(this@VoiceAgentService, Color.rgb(31, 76, 166), 28, AgentDesign.accent)
            isClickable = true
            isFocusable = true
            contentDescription = "Audio AI Agent microphone"
            setOnClickListener { openCommand() }
            setOnLongClickListener { stopAgent(); true }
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

    internal fun openCommand() {
        if (busy || !overlayReady || !unlocked()) return
        val target = rootInActiveWindow?.packageName?.toString()
        busy = true
        try {
            startActivity(Intent(this, AgentCommandActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("target", target))
        } catch (_: RuntimeException) {
            busy = false; report("Unable to open voice control.")
        }
    }

    internal fun enqueue(plan: List<VoiceCommand>, target: String?) {
        if (plan.size !in 1..4) { busy = false; return }
        handler.postDelayed({ execute(plan, 0, target, 0) }, 450)
    }

    private fun execute(plan: List<VoiceCommand>, index: Int, target: String?, attempt: Int) {
        if (!overlayReady || !unlocked()) { busy = false; return }
        if (index == plan.size) { busy = false; report("Plan finished: ${plan.size} action(s) requested"); return }
        val action = plan[index]
        fun failed(message: String) { busy = false; report("Step ${index+1}: "+message) }
        fun next(expected: String?) {
            handler.postDelayed({ execute(plan, index+1, expected, 0) }, 650)
        }
        if (action == VoiceCommand.Stop) { stopAgent(); report("Agent off"); return }
        if (action is VoiceCommand.Open) {
            val expected = openApp(action.label)
            if (expected == null) failed("App not found or ambiguous") else {
                // Wait for the launched app to be in the foreground before proceeding.
                verifyLaunch(plan, index, expected, 0)
            }
            return
        }
        if (action == VoiceCommand.Home) {
            if (performGlobalAction(GLOBAL_ACTION_HOME)) next(null) else failed("Home action rejected")
            return
        }
        val root = rootInActiveWindow
        if (target == null || root == null || root.packageName?.toString() != target) {
            if (attempt < 6 && target != null) handler.postDelayed({ execute(plan,index,target,attempt+1) },250)
            else failed("Original screen unavailable; no action taken")
            return
        }
        if (action == VoiceCommand.Inspect) {
            val controls = mediaControls(root)
            if (controls.isEmpty()) failed("No supported media controls visible")
            else { report("Visible controls: "+controls.joinToString(", ")); next(target) }
            return
        }
        val ok = when (action) {
            VoiceCommand.Back -> performGlobalAction(GLOBAL_ACTION_BACK)
            is VoiceCommand.Scroll -> allowedScreen(target) && scroll(root, action.forward)
            is VoiceCommand.Media -> allowedScreen(target) && clickMedia(root, action.labels)
            else -> false
        }
        if (!ok) failed("Supported control not found; stopped")
        else next(if (action == VoiceCommand.Back) null else target)
    }

    private fun verifyLaunch(plan: List<VoiceCommand>, index: Int, expected: String, attempt: Int) {
        if (!overlayReady || !unlocked()) { busy = false; return }
        if (rootInActiveWindow?.packageName?.toString() == expected) {
            handler.postDelayed({ execute(plan,index+1,expected,0) },350)
        } else if (attempt < 15) {
            handler.postDelayed({ verifyLaunch(plan,index,expected,attempt+1) },300)
        } else { busy = false; report("Opened app was not verified; stopped") }
    }

    private fun mediaControls(root: AccessibilityNodeInfo): List<String> {
        val safe = setOf("play","pause","next","previous","next track","previous track","next song","previous song","አጫውት")
        if (root.packageName?.toString() !in setOf(packageName,"com.google.android.youtube","com.google.android.apps.youtube.music","com.spotify.music","org.videolan.vlc")) return emptyList()
        return nodes(root).filter { it.isVisibleToUser && it.isEnabled && it.isClickable && !it.isEditable }
            .flatMap { sequenceOf(it.text,it.contentDescription) }
            .mapNotNull { it?.toString()?.trim()?.lowercase(Locale.ROOT) }
            .filter { it in safe }.distinct().take(8).toList()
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

    private fun openApp(label: String): String? {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val candidates = packageManager.queryIntentActivities(launcher, 0).filter {
            it.loadLabel(packageManager).toString().trim().lowercase(Locale.ROOT) == label
        }
        if (candidates.size != 1) return null
        val info = candidates.single().activityInfo
        return runCatching {
            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(info.packageName, info.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            info.packageName
        }.getOrNull()
    }

    private fun report(message: String) {
        prefs.edit().putString(AgentPreferences.LAST_RESULT, message).apply()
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
