package com.example.safepath_test1.wear.sensors

import org.junit.Assert.assertEquals
import org.junit.Test

class SensorTimeTest {
    @Test
    fun sensorEventEpochMs_subtractsHowLongAgoItWasMeasured() {
        // 지금 실제 시각 10,000ms, 경과 시간 5초. 측정은 경과 4.7초(300ms 전)에 있었다.
        val measured =
            sensorEventEpochMs(
                eventNanos = 4_700_000_000L,
                nowMs = 10_000L,
                nowElapsedNanos = 5_000_000_000L,
            )
        assertEquals(9_700L, measured)
    }

    @Test
    fun sensorEventEpochMs_keepsBunchedEventsApart() {
        // 워치가 멈췄다가 50ms 간격으로 측정된 값 3개를 같은 순간에 몰아 받아도 시각이 겹치지 않는다.
        val now = 10_000L
        val elapsed = 5_000_000_000L
        val times =
            listOf(4_850_000_000L, 4_900_000_000L, 4_950_000_000L)
                .map { sensorEventEpochMs(it, now, elapsed) }
        assertEquals(listOf(9_850L, 9_900L, 9_950L), times)
    }
}
