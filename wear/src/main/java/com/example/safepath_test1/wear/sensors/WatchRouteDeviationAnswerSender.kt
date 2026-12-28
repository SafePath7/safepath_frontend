package com.example.safepath_test1.wear.sensors

import android.content.Context
import com.example.safepath_test1.wear.comm.DataLayerPaths
import com.example.safepath_test1.wear.comm.RouteDeviationAnswerKeys

private const val TAG = "WatchRouteDeviationAnswer"

/**
 * 경로 이탈 확인 질문의 답([answer]: RouteDeviationAnswers의 값)을 폰에 보낸다. WatchRiskAnswerSender와 같은 방식이다.
 * 폰은 이 답을 자기 경로 이탈 화면의 답과 똑같이 처리한다(백엔드 전송·경로 재탐색).
 */
internal object WatchRouteDeviationAnswerSender {

    fun send(context: Context, questionId: String, answer: String) {
        DataLayerSender.putUrgent(
            context = context,
            path = DataLayerPaths.ROUTE_DEVIATION_ANSWER,
            tag = TAG,
            failureMessage = "Failed to send route deviation answer to phone",
            successMessage = "Route deviation answer $answer sent to phone questionId=$questionId",
        ) {
            putString(RouteDeviationAnswerKeys.QUESTION_ID, questionId)
            putString(RouteDeviationAnswerKeys.ANSWER, answer)
            putLong(RouteDeviationAnswerKeys.ANSWERED_AT, System.currentTimeMillis())
        }
    }
}
