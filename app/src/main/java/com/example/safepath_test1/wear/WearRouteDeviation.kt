package com.example.safepath_test1.wear

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 앱이 늦게 열렸을 때 이보다 오래된 워치 답은 처리하지 않는다(ms). 경로 이탈 질문은 15초 안에 답해야 한다. */
private const val WATCH_ANSWER_MAX_AGE_MS = 30_000L

/**
 * 워치의 경로 이탈 답을 SafePathMain의 경로 이탈 화면에 넘긴다(명세 W-03).
 * WearRouteDeviationRelayService가 [onWatchAnswer]로 넣고, SafePathMain이 [answer]를 받아 같은 질문이면
 * 기존 answer()로 처리한 뒤 [consume]한다. 백엔드 전송·경로 재탐색·시간 초과는 폰이 기존대로 한다.
 */
internal object WearRouteDeviation {
    /** 워치가 보낸 답. [answer]는 RouteDeviationAnswers의 값이고, [receivedAt]은 폰이 받은 시각(ms)이다. */
    internal data class Answer(val questionId: String, val answer: String, val receivedAt: Long)

    private val answerFlow = MutableStateFlow<Answer?>(null)

    /** 아직 처리하지 않은 워치 답. 없으면 null이다. */
    val answer: StateFlow<Answer?> = answerFlow.asStateFlow()

    /** 워치의 답을 받았다. */
    fun onWatchAnswer(questionId: String, answer: String) {
        if (questionId.isBlank()) return
        answerFlow.value = Answer(questionId, answer, System.currentTimeMillis())
    }

    /** 처리할 답을 지운다. 오래된 답이면 false를 돌려준다(처리하지 말고 버린다). */
    fun consume(answer: Answer): Boolean {
        answerFlow.compareAndSet(answer, null)
        return System.currentTimeMillis() - answer.receivedAt <= WATCH_ANSWER_MAX_AGE_MS
    }

    fun reset() {
        answerFlow.value = null
    }
}
