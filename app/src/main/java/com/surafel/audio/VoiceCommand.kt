package com.surafel.audio

import java.util.Locale

internal sealed class VoiceCommand {
    object Home : VoiceCommand()
    object Back : VoiceCommand()
    object Stop : VoiceCommand()
    object Inspect : VoiceCommand()
    data class Open(val label: String) : VoiceCommand()
    data class Scroll(val forward: Boolean) : VoiceCommand()
    data class Media(val labels: Set<String>) : VoiceCommand()
    fun description(): String = when (this) {
        Home -> "Go home"
        Back -> "Go back"
        Stop -> "Turn off agent"
        Inspect -> "Inspect available media controls"
        is Open -> "Open " + label
        is Scroll -> if (forward) "Scroll down" else "Scroll up"
        is Media -> "Media: " + labels.first()
    }
    companion object {
        fun plan(raw: String): List<VoiceCommand>? {
            if (raw.length > 300) return null
            val normalized = raw.lowercase(Locale.ROOT).trim().trimEnd('.', '!', '?', '።')
            val parts = normalized.split(Regex("\\s*(?:,?\\s+and then\\s+|,?\\s+then\\s+|\\s+and\\s+|\\s+ከዛ\\s+|\\s+ከዚያ\\s+|[;፤])\\s*"))
            if (parts.size !in 1..4 || parts.any { it.isBlank() }) return null
            val result = parts.map { parse(it) ?: return null }
            if (Stop in result && result.size != 1) return null
            return result
        }
        fun parse(raw: String): VoiceCommand? {
            val s = raw.trim().lowercase(Locale.ROOT).trimEnd('.', '!', '?', '።').trim()
                .removePrefix("please ").removeSuffix(" please").replace(Regex("\\s+"), " ")
            return when (s) {
                "home", "go home", "go to home", "go to home screen", "መነሻ", "ወደ መነሻ" -> Home
                "back", "go back", "return", "ተመለስ", "ወደ ኋላ" -> Back
                "stop agent", "turn off agent", "አቁም" -> Stop
                "screen controls", "inspect screen", "what can i tap", "ስክሪን ተመልከት" -> Inspect
                "scroll down", "swipe up", "move down", "ወደ ታች", "ወደ ታች ሂድ", "ወደ ታች scroll አድርግ" -> Scroll(true)
                "scroll up", "swipe down", "move up", "ወደ ላይ", "ወደ ላይ ሂድ", "ወደ ላይ scroll አድርግ" -> Scroll(false)
                "play", "tap play", "play music", "resume playback", "አጫውት" -> Media(setOf("play", "አጫውት"))
                "pause", "tap pause", "pause music", "pause playback", "ለአፍታ አቁም" -> Media(setOf("pause", "ለአፍታ አቁም"))
                "next track", "next song", "skip song", "ቀጣይ ዘፈን" -> Media(setOf("next track", "next song", "next"))
                "previous track", "previous song", "ቀዳሚ ዘፈን" -> Media(setOf("previous track", "previous song", "previous"))
                else -> {
                    val label = when {
                        s.startsWith("open ") -> s.removePrefix("open ")
                        s.startsWith("launch ") -> s.removePrefix("launch ")
                        s.startsWith("start ") -> s.removePrefix("start ")
                        s.endsWith(" ክፈት") -> s.removeSuffix(" ክፈት")
                        s.startsWith("ክፈት ") -> s.removePrefix("ክፈት ")
                        else -> ""
                    }.trim()
                    val aliases = mapOf("ዩቲዩብ" to "youtube", "ቴሌግራም" to "telegram", "ክሮም" to "chrome")
                    if (label.isNotBlank() && label.length <= 80) Open(aliases[label] ?: label) else null
                }
            }
        }
    }
}
