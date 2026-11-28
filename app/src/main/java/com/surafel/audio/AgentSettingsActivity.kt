package com.surafel.audio

import android.content.Intent
import android.graphics.Color
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

internal object AgentPreferences {
    const val FILE = "audio_voice_agent"
    const val ENABLED = "enabled"
    const val LANGUAGE = "language"
}

class AgentSettingsActivity : AudioToolPageActivity() {
    private val agentPrefs by lazy { getSharedPreferences(AgentPreferences.FILE, MODE_PRIVATE) }
    private lateinit var status: TextView
    private lateinit var toggle: Switch
    private var updating = false
    override fun pageTitle() = "AI Agent"

    override fun buildContent(): View = contentColumn().apply {
        addView(sectionTitle("Voice control", "Optional • no root • initial release"))
        val controls = panel()
        status = TextView(this@AgentSettingsActivity).apply {
            textSize = 16f
            setTextColor(Color.WHITE)
        }
        controls.addView(status)
        toggle = Switch(this@AgentSettingsActivity).apply {
            text = "Activate AI Agent"
            setTextColor(Color.WHITE)
            textSize = 17f
            setPadding(0, dp(16), 0, dp(16))
            setOnCheckedChangeListener { _, checked ->
                if (!updating) {
                    agentPrefs.edit().putBoolean(AgentPreferences.ENABLED, checked).apply()
                    if (checked) {
                        VoiceAgentService.current?.refresh()
                        if (VoiceAgentService.current == null) openPermission()
                    } else {
                        VoiceAgentService.current?.stopAgent()
                    }
                    updateStatus()
                }
            }
        }
        controls.addView(toggle)
        controls.addView(actionButton("Android Accessibility permission") { openPermission() },
            LinearLayout.LayoutParams(-1, dp(52)))
        addView(controls)
        addView(sectionTitle("Speech language", "The Android speech provider handles microphone access."))
        val languages = panel()
        val languageStatus = TextView(this@AgentSettingsActivity).apply {
            setTextColor(Color.WHITE)
            text = if (agentPrefs.getString(AgentPreferences.LANGUAGE, "am-ET") == "am-ET") "አማርኛ" else "English"
        }
        languages.addView(languageStatus)
        listOf("አማርኛ" to "am-ET", "English" to "en-US").forEach { (label, code) ->
            languages.addView(actionButton(label) {
                agentPrefs.edit().putString(AgentPreferences.LANGUAGE, code).apply()
                languageStatus.text = label
            }, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(8) })
        }
        addView(languages)
        addView(sectionTitle("How to use", "Enable the service, then tap the floating mic button from another app."))
        addView(TextView(this@AgentSettingsActivity).apply {
            setTextColor(Color.rgb(213, 225, 245))
            textSize = 15f
            text = "Open YouTube / YouTube ክፈት\nScroll down / ወደ ታች\nBack / ተመለስ\nHome / መነሻ\nTap play / አጫውት\nStop agent / አቁም\n\nOnly supported explicit commands execute. No always-on recording, screenshots, payments, messages, or automatic submissions. Speech availability and offline support depend on your installed speech provider; it may use the network."
        })
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    private fun openPermission() {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun updateStatus() {
        if (!::toggle.isInitialized) return
        val enabled = agentPrefs.getBoolean(AgentPreferences.ENABLED, false)
        updating = true
        toggle.isChecked = enabled
        updating = false
        status.text = when {
            !enabled -> "OFF"
            VoiceAgentService.current?.overlayReady == true -> "ON • floating voice control available"
            else -> "Waiting for Accessibility permission / service connection"
        }
    }
}
