package com.example.safepath_test1.wear.state

/** 경로 이탈 확인 질문의 응답 시간(명세 W-03). 폰 화면과 같은 15초다. 테두리 링 비율의 기준이 된다. */
internal const val ROUTE_DEVIATION_COUNTDOWN_MS = 15_000L

/**
 * 워치에 띄운 경로 이탈 확인 질문(명세 W-03). 폰의 "경로에서 벗어났어요" 화면을 따라 뜨고 닫힌다.
 * [deadlineAt]은 폰이 보낸 응답 마감 시각(ms)이라, 폰과 워치가 같은 남은 초를 보여 준다.
 */
internal data class RouteDeviationPrompt(
    val questionId: String,
    val deadlineAt: Long,
) {
    /** 남은 시간(ms). 0이면 시간이 다 됐다. */
    fun remainingMs(now: Long): Long = (deadlineAt - now).coerceAtLeast(0L)
}

/**
 * 마감 시각이 [deadlineAt]인 질문을 지금([now]) 띄워도 되는지. 시각이 없거나 이미 마감이 지났으면 띄우지 않는다.
 * 폰·워치 시계 차이를 [RELEASE_CLOCK_SKEW_MS]만큼 봐준다.
 */
internal fun isRouteDeviationOpen(deadlineAt: Long, now: Long): Boolean =
    deadlineAt > 0L && now < deadlineAt + RELEASE_CLOCK_SKEW_MS
