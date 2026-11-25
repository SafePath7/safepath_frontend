package com.example.safepath_test1.wear

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RiskEventTrackerTest {
    @Test
    fun shouldAsk_onlyWhenTheEventChanges() {
        val tracker = RiskEventTracker()
        assertFalse(tracker.shouldAsk("s1", null))
        assertTrue(tracker.shouldAsk("s1", 101L))
        // 같은 이벤트에 묶인 다음 창(grouped)은 다시 묻지 않는다.
        assertFalse(tracker.shouldAsk("s1", 101L))
        assertFalse(tracker.shouldAsk("s1", null))
        assertTrue(tracker.shouldAsk("s1", 102L))
    }

    @Test
    fun shouldAsk_startsOverForANewSession() {
        val tracker = RiskEventTracker()
        assertTrue(tracker.shouldAsk("s1", 101L))
        assertTrue(tracker.shouldAsk("s2", 101L))
    }
}
