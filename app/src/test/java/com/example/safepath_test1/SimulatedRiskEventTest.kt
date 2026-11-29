package com.example.safepath_test1

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SimulatedRiskEventTest {
    private val response = """{"session_id":"session-a","event_id":42,"event_status":"created","mode":"model","risk_type":"danger_phrase","risk_score":0.92,"is_danger":true}"""

    @Test fun acceptsDangerForActiveSession() {
        val event = requireNotNull(SimulatedRiskEvent.fromJson(response, "session-a"))
        assertEquals(42L, event.eventId)
        assertEquals("danger_phrase", event.riskType)
        assertEquals(0.92, event.riskScore, 0.0)
    }

    @Test fun rejectsOtherSessionAndNonDangerOrMissingEvent() {
        assertNull(SimulatedRiskEvent.fromJson(response, "session-b"))
        assertNull(SimulatedRiskEvent.fromJson(response.replace("true", "false"), "session-a"))
        assertNull(SimulatedRiskEvent.fromJson(response.replace("42", "null"), "session-a"))
        assertNull(SimulatedRiskEvent.fromJson(response.replace("created", "failed"), "session-a"))
        assertNull(SimulatedRiskEvent.fromJson("invalid", "session-a"))
    }
}
