package com.example.safepath_test1.wear

/**
 * AI 분석 응답의 위험 이벤트 중 워치에 새로 물어봐야 하는 것만 고른다.
 *
 * AI 서버는 3초 창을 1초씩 밀며 분석해서 같은 위험이 연속으로 나오고, 한 세션에서 이벤트를 만든 뒤 30초 안의 위험은
 * 같은 event_id로 묶어 돌려준다. 그래서 event_id가 바뀔 때만 확인 질문을 띄운다(AI 저장소 docs/api/README.md).
 * 세션이 바뀌면 처음부터 다시 본다.
 */
internal class RiskEventTracker {
    private var lastSessionId: String? = null
    private var lastEventId: Long? = null

    /** 세션 [sessionId]의 응답에 온 [eventId]로 워치에 새 질문을 보내야 하면 true를 돌려주고 기억한다. */
    @Synchronized
    fun shouldAsk(sessionId: String, eventId: Long?): Boolean {
        if (sessionId != lastSessionId) {
            lastSessionId = sessionId
            lastEventId = null
        }
        if (eventId == null || eventId == lastEventId) return false
        lastEventId = eventId
        return true
    }
}
