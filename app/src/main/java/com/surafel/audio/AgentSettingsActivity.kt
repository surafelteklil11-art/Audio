package com.surafel.audio

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

internal object AgentPreferences {
    const val FILE = "audio_voice_agent"
    const val ENABLED = "enabled"
    const val LANGUAGE = "language"
    const val LAST_RESULT = "last_result"
}

class AgentSettingsActivity : AppCompatActivity() {
    private val agentPrefs by lazy { getSharedPreferences(AgentPreferences.FILE, MODE_PRIVATE) }
    private lateinit var status: TextView
    private lateinit var detail: TextView
    private lateinit var history: TextView
    private lateinit var language: TextView
    private lateinit var orb: AgentOrb
    private lateinit var toggle: Switch
    private var updating = false
    private val prefsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        if (!isFinishing) updateStatus()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        val layout = AgentDesign.column(c)
        val scroll = ScrollView(c).apply { isFillViewport = true; setBackgroundColor(AgentDesign.ink); addView(layout) }
        val header = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(AgentDesign.button(c, "‹") { finish() }, LinearLayout.LayoutParams(AgentDesign.dp(c, 52), -2))
        header.addView(AgentDesign.text(c, "   AI Agent", 23f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(AgentDesign.text(c, "V2", 13f, AgentDesign.accent, true))
        AgentDesign.add(layout, header, gap = 0)
        orb = AgentOrb(c)
        AgentDesign.add(layout, orb, 210, 0)
        status = AgentDesign.text(c, "", 28f, bold = true).apply { gravity = Gravity.CENTER }
        detail = AgentDesign.text(c, "", 14f, AgentDesign.secondary).apply { gravity = Gravity.CENTER }
        AgentDesign.add(layout, status, gap = 0); AgentDesign.add(layout, detail, gap = 6)
        toggle = Switch(c).apply {
            text = "Activate AI Agent"; textSize = 17f; setTextColor(android.graphics.Color.WHITE)
            background = AgentDesign.bg(c, AgentDesign.surface)
            setPadding(AgentDesign.dp(c, 16), AgentDesign.dp(c, 12), AgentDesign.dp(c, 16), AgentDesign.dp(c, 12))
            setOnCheckedChangeListener { _, checked ->
                if (!updating) {
                    agentPrefs.edit().putBoolean(AgentPreferences.ENABLED, checked).apply()
                    if (checked) {
                        VoiceAgentService.current?.refresh()
                        if (VoiceAgentService.current == null) openPermission()
                    } else VoiceAgentService.current?.stopAgent()
                    updateStatus()
                }
            }
        }
        AgentDesign.add(layout, toggle, 66, 24)
        AgentDesign.add(layout, AgentDesign.button(c, "Open accessibility permissions") { openPermission() })
        AgentDesign.add(layout, AgentDesign.button(c, "Start a command", true) { VoiceAgentService.current?.openCommand() })
        AgentDesign.add(layout, AgentDesign.text(c, "LANGUAGE", 12f, AgentDesign.accent, true), gap = 24)
        language = AgentDesign.text(c, "", 16f)
        AgentDesign.add(layout, language)
        val row = LinearLayout(c)
        listOf("አማርኛ" to "am-ET", "English" to "en-US").forEach { (label, code) ->
            row.addView(AgentDesign.button(c, label) {
                agentPrefs.edit().putString(AgentPreferences.LANGUAGE, code).apply()
                updateStatus()
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = AgentDesign.dp(c, 6) })
        }
        AgentDesign.add(layout, row)
        AgentDesign.add(layout, AgentDesign.text(c, "CAPABILITIES", 12f, AgentDesign.accent, true), gap = 24)
        listOf("Voice • live transcript and editable commands", "Task plans • review up to four steps", "Screen controls • inspect supported visible media controls", "Privacy • mic only during your session; no raw screen uploads").forEach {
            AgentDesign.add(layout, AgentDesign.text(c, it, 15f).apply {
                background = AgentDesign.bg(c, AgentDesign.surface)
                setPadding(AgentDesign.dp(c, 16), AgentDesign.dp(c, 14), AgentDesign.dp(c, 16), AgentDesign.dp(c, 14))
            }, gap = 8)
        }
        AgentDesign.add(layout, AgentDesign.text(c, "LAST ACTIVITY", 12f, AgentDesign.accent, true), gap = 24)
        history = AgentDesign.text(c, "", 14f, AgentDesign.secondary)
        AgentDesign.add(layout, history)
        AgentDesign.add(layout, AgentDesign.text(c, "Try: Open YouTube and then scroll down.\nLocal mode supports navigation and media commands. Speech recognition may use your installed provider's network service.", 14f, AgentDesign.secondary))
        setContentView(scroll)
    }
    override fun onStart() { super.onStart(); agentPrefs.registerOnSharedPreferenceChangeListener(prefsListener); updateStatus() }
    override fun onStop() { agentPrefs.unregisterOnSharedPreferenceChangeListener(prefsListener); super.onStop() }
    override fun onResume() { super.onResume(); updateStatus() }
    private fun openPermission() { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
    private fun updateStatus() {
        if (!::toggle.isInitialized) return
        val enabled = agentPrefs.getBoolean(AgentPreferences.ENABLED, false)
        val ready = VoiceAgentService.current?.overlayReady == true
        updating = true; toggle.isChecked = enabled; updating = false
        orb.active = ready
        status.text = if (ready) "Ready to assist" else if (enabled) "Permission needed" else "Agent is offline"
        detail.text = if (ready) "Tap the floating orb from another app" else if (enabled) "Enable Audio AI Agent in Android Accessibility" else "Activate when you want to use it"
        language.text = if (agentPrefs.getString(AgentPreferences.LANGUAGE, "am-ET") == "am-ET") "አማርኛ • Amharic" else "English"
        history.text = agentPrefs.getString(AgentPreferences.LAST_RESULT, "No commands completed yet.")
    }
}
