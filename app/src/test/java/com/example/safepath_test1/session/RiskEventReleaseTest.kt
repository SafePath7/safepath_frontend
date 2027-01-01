package com.example.safepath_test1.session

import com.example.safepath_test1.api.RiskEventDetail
import org.junit.Assert.assertEquals
import org.junit.Test

class RiskEventReleaseTest {
    // 2026-12-29T07:00:00Z
    private val releasedAt = 1_798_527_600_000L

    private fun event(
        id: Long,
        status: String,
        detectedAt: String = "2026-12-29T06:59:00Z",
        eventType: String = "scream",
        sessionId: String = "session",
    ) = RiskEventDetail(id, 1L, sessionId, eventType, "", status, detectedAt)

    @Test
    fun release_resolvesEveryConfirmedEventWhateverRaisedIt() {
        val events = listOf(
            event(1L, "CONFIRMED"),
            event(2L, "CONFIRMED", eventType = "SOS"),
            event(3L, "CONFIRMED", eventType = "ROUTE_TIMEOUT"),
        )
        val targets = riskReleaseTargets(events, "session", releasedAt)
        assertEquals(listOf(1L, 2L, 3L), targets.toResolve)
        assertEquals(emptyList<Long>(), targets.toDismiss)
    }

    @Test
    fun release_dismissesOnlyPendingEventsDetectedBeforeIt() {
        val events = listOf(
            event(1L, "PENDING"),
            // 해제한 뒤에 감지된 위험은 새로 물어야 한다.
            event(2L, "PENDING", detectedAt = "2026-12-29T07:00:05Z"),
            event(3L, "PENDING", eventType = "SOS"),
        )
        assertEquals(RiskReleaseTargets(listOf(1L), emptyList()), riskReleaseTargets(events, "session", releasedAt))
    }

    @Test
    fun release_leavesFinishedEventsAndOtherSessions() {
        val events = listOf(
            event(1L, "RESOLVED"),
            event(2L, "DISMISSED"),
            event(3L, "CONFIRMED", sessionId = "other"),
            event(4L, "PENDING", sessionId = "other"),
        )
        assertEquals(RiskReleaseTargets(emptyList(), emptyList()), riskReleaseTargets(events, "session", releasedAt))
    }
}
