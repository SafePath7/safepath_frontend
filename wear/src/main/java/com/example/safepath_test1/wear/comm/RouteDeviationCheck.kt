package com.example.safepath_test1.wear.comm

import com.google.android.gms.wearable.DataMap

/**
 * 폰이 보낸 경로 이탈 확인 질문([DataLayerPaths.ROUTE_DEVIATION_CHECK]).
 * [state]는 [RouteDeviationStates]의 값이고, [deadlineAt]은 응답 마감 시각(ms)이다.
 */
internal data class RouteDeviationCheck(
    val questionId: String,
    val state: String,
    val deadlineAt: Long,
)

/** ROUTE_DEVIATION_CHECK DataMap을 읽는다. 값이 빠져 있으면 빈 문자열과 0이 되고, 그런 질문은 띄우지 않는다. */
internal fun DataMap.toRouteDeviationCheck(): RouteDeviationCheck =
    RouteDeviationCheck(
        questionId = getString(RouteDeviationCheckKeys.QUESTION_ID, ""),
        state = getString(RouteDeviationCheckKeys.STATE, ""),
        deadlineAt = getLong(RouteDeviationCheckKeys.DEADLINE_AT),
    )
