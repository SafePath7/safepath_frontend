package com.example.safepath_test1.wear.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteDeviationTest {
    @Test
    fun remainingMs_countsDownToZeroFromThePhoneDeadline() {
        val prompt = RouteDeviationPrompt("q-1", deadlineAt = 115_000L)
        assertEquals(ROUTE_DEVIATION_COUNTDOWN_MS, prompt.remainingMs(100_000L))
        assertEquals(1_000L, prompt.remainingMs(114_000L))
        assertEquals(0L, prompt.remainingMs(120_000L))
    }

    @Test
    fun isRouteDeviationOpen_rejectsMissingOrPassedDeadlines() {
        assertTrue(isRouteDeviationOpen(deadlineAt = 115_000L, now = 100_000L))
        // 폰 시계가 조금 빨라도 마감 직후 몇 초는 봐준다.
        assertTrue(isRouteDeviationOpen(115_000L, 115_000L + RELEASE_CLOCK_SKEW_MS - 1))
        assertFalse(isRouteDeviationOpen(115_000L, 115_000L + RELEASE_CLOCK_SKEW_MS))
        assertFalse(isRouteDeviationOpen(deadlineAt = 0L, now = 100_000L))
    }
}
