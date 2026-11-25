package com.example.safepath_test1.wear

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Test

class AiMotionPayloadTest {
    // JSON은 키 순서와 상관없이 읽힌다. 실기기(ART)와 JVM에서 Gson의 키 순서가 달라서 파싱한 값끼리 비교한다.
    private fun assertSameJson(expected: String, actual: String) =
        assertEquals(JsonParser.parseString(expected), JsonParser.parseString(actual))

    @Test
    fun aiMotionJson_matchesTheFormatAgreedWithAi() {
        val samples =
            listOf(
                MotionSample(1_000L, 0.5f, 9.75f, -0.25f, 0.0f, 0.125f, -1.5f),
                MotionSample(1_050L, 0.0f, 9.5f, 0.0f, 0.25f, 0.0f, 0.0f),
            )
        assertSameJson(
            "{\"rate_hz\":20,\"source\":\"watch\",\"samples\":" +
                "[[1000,0.5,9.75,-0.25,0.0,0.125,-1.5],[1050,0.0,9.5,0.0,0.25,0.0,0.0]]}",
            aiMotionJson(samples, AI_MOTION_SOURCE_WATCH),
        )
    }

    @Test
    fun aiMotionJson_emptyWindow_keepsTheShape() {
        assertSameJson(
            "{\"rate_hz\":20,\"source\":\"phone\",\"samples\":[]}",
            aiMotionJson(emptyList(), AI_MOTION_SOURCE_PHONE),
        )
    }
}
