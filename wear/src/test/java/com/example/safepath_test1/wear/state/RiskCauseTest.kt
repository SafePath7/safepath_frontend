package com.example.safepath_test1.wear.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RiskCauseTest {
    @Test
    fun voiceAndSoundTypes_areVoice() {
        val types =
            listOf("danger_phrase", "scream", "shout", "glass_break", "impact", "loud_sound")
        for (type in types) {
            assertEquals(type, RiskCause.Voice, riskCauseOf(type))
        }
    }

    @Test
    fun motionTypes_areImpact() {
        for (type in listOf("fall", "motion_impact", "struggle")) {
            assertEquals(type, RiskCause.Impact, riskCauseOf(type))
        }
    }

    @Test
    fun caseAndSpaces_areIgnored() {
        assertEquals(RiskCause.Impact, riskCauseOf(" FALL "))
    }

    @Test
    fun unknownOrMissingTypes_haveNoCause() {
        assertNull(riskCauseOf("UNKNOWN"))
        assertNull(riskCauseOf(""))
        assertNull(riskCauseOf(null))
    }
}
