package com.surafel.audio

import org.junit.Assert.*
import org.junit.Test

class VoiceCommandTest {
    @Test fun compoundPlan() {
        val plan = VoiceCommand.plan("Please open YouTube and then scroll down")
        assertEquals(listOf(VoiceCommand.Open("youtube"), VoiceCommand.Scroll(true)), plan)
    }
    @Test fun amharicPlan() {
        assertEquals(listOf(VoiceCommand.Open("youtube"), VoiceCommand.Scroll(true)),
            VoiceCommand.plan("ዩቲዩብ ክፈት ከዛ ወደ ታች"))
    }
    @Test fun rejectsPartialAndExcessivePlans() {
        assertNull(VoiceCommand.plan("open YouTube; send money"))
        assertNull(VoiceCommand.plan("home;back;home;back;home"))
        assertNull(VoiceCommand.plan("stop agent;open YouTube"))
    }
    @Test fun supportedControls() {
        assertEquals(VoiceCommand.Inspect, VoiceCommand.parse("inspect screen"))
        assertEquals(VoiceCommand.Scroll(false), VoiceCommand.parse("swipe down"))
    }
}
