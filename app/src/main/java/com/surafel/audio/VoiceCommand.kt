package com.surafel.audio

import java.util.Locale

/** A deliberately bounded, local command parser; no autonomous model or network call. */
internal sealed class VoiceCommand {
    object Home : VoiceCommand()
    object Back : VoiceCommand()
    object Stop : VoiceCommand()
    data class Open(val label: String) : VoiceCommand()
    data class Scroll(val forward: Boolean) : VoiceCommand()
    data class Media(val labels: Set<String>) : VoiceCommand()

    companion object {
        fun parse(raw: String): VoiceCommand? {
            val s = raw.trim().lowercase(Locale.ROOT).trimEnd('.', '!', '?', '።').trim()
            return when (s) {
                "home", "go home", "መነሻ", "ወደ መነሻ" -> Home
                "back", "go back", "ተመለስ", "ወደ ኋላ" -> Back
                "stop agent", "turn off agent", "አቁም" -> Stop
                "scroll down", "ወደ ታች", "ወደ ታች ሂድ" -> Scroll(true)
                "scroll up", "ወደ ላይ", "ወደ ላይ ሂድ" -> Scroll(false)
                "play", "tap play", "አጫውት" -> Media(setOf("play", "አጫውት"))
                "pause", "tap pause", "ለአፍታ አቁም" -> Media(setOf("pause", "ለአፍታ አቁም"))
                "next track", "next song", "ቀጣይ ዘፈን" -> Media(setOf("next track", "next song", "next"))
                "previous track", "previous song", "ቀዳሚ ዘፈን" -> Media(setOf("previous track", "previous song", "previous"))
                else -> {
                    val label = when {
                        s.startsWith("open ") -> s.removePrefix("open ").trim()
                        s.endsWith(" ክፈት") -> s.removeSuffix(" ክፈት").trim()
                        else -> ""
                    }
                    if (label.isNotBlank() && label.length <= 80) Open(label) else null
                }
            }
        }
    }
}
