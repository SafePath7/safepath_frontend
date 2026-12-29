package com.example.safepath_test1.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RiskEventTimeoutTest {
    @Test
    fun pendingEvent_isNotExpiredBeforeTimeout() {
        val tracker = PendingRiskTracker(timeoutMs = 70_000L)
        assertEquals(emptyList<Long>(), tracker.expired(listOf(1L), now = 1_000L))
        assertEquals(emptyList<Long>(), tracker.expired(listOf(1L), now = 70_999L))
    }

    @Test
    fun pendingEvent_expiresOnceTimeoutHasPassedSinceFirstSeen() {
        val tracker = PendingRiskTracker(timeoutMs = 70_000L)
        tracker.expired(listOf(1L), now = 1_000L)
        assertEquals(listOf(1L), tracker.expired(listOf(1L), now = 71_000L))
    }

    @Test
    fun eachEvent_isTimedFromWhenItWasFirstSeen() {
        val tracker = PendingRiskTracker(timeoutMs = 70_000L)
        tracker.expired(listOf(1L), now = 0L)
        tracker.expired(listOf(1L, 2L), now = 30_000L)
        assertEquals(listOf(1L), tracker.expired(listOf(1L, 2L), now = 70_000L))
        assertEquals(listOf(1L, 2L), tracker.expired(listOf(1L, 2L), now = 100_000L))
    }

    @Test
    fun answeredEvent_isForgotten() {
        val tracker = PendingRiskTracker(timeoutMs = 70_000L)
        tracker.expired(listOf(1L), now = 0L)
        // 답이 와서 더는 PENDING이 아니다.
        assertEquals(emptyList<Long>(), tracker.expired(emptyList(), now = 60_000L))
        // 같은 ID가 다시 PENDING으로 보이면 그때부터 새로 센다.
        assertEquals(emptyList<Long>(), tracker.expired(listOf(1L), now = 80_000L))
        assertEquals(listOf(1L), tracker.expired(listOf(1L), now = 150_000L))
    }

    @Test
    fun retryLater_waitsAnotherTimeoutBeforeExpiringAgain() {
        val tracker = PendingRiskTracker(timeoutMs = 70_000L)
        tracker.expired(listOf(1L), now = 0L)
        assertEquals(listOf(1L), tracker.expired(listOf(1L), now = 70_000L))
        tracker.retryLater(1L, now = 70_000L)
        assertEquals(emptyList<Long>(), tracker.expired(listOf(1L), now = 73_000L))
        assertEquals(listOf(1L), tracker.expired(listOf(1L), now = 140_000L))
    }

    @Test
    fun defaultTimeout_isLongerThanTheLatestWatchAnswer() {
        // 워치는 보낸 지 35초 안의 질문까지 띄우고(30초 + 시계 오차 5초) 거기서 30초를 센다.
        val latestWatchAnswerMs = 35_000L + 30_000L
        assertTrue(PENDING_RISK_TIMEOUT_MS > latestWatchAnswerMs)
    }
}
