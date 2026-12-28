package com.example.safepath_test1.wear.presentation

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.example.safepath_test1.wear.comm.RiskAnswers
import com.example.safepath_test1.wear.comm.SosRequestActions
import com.example.safepath_test1.wear.sensors.WatchRiskAnswerSender
import com.example.safepath_test1.wear.sensors.WatchRouteDeviationAnswerSender
import com.example.safepath_test1.wear.sensors.WatchSosSender

/**
 * 워치 화면의 버튼과 타이머가 부르는 동작을 모은 것. [state]를 바꾸는 일과 폰에 보내는 일(Watch*Sender)을
 * 동작마다 한 함수로 묶는다. 화면 분기는 WearApp이, 값이 바뀌는 규칙은 [WearAppState]와 AlertState가 맡는다.
 *
 * 함수 안의 호출 순서와, 화면과 전송에 같은 시각 값을 쓰는 부분은 폰과 맞춘 약속이라 바꾸지 않는다.
 */
internal class WearAppActions(
    private val context: Context,
    private val state: WearAppState,
) {
    // ---- 위험 확인 질문 ----

    /** 확인 질문의 "괜찮아요": 폰에 답을 보내고 평소 화면으로 돌아간다. */
    fun confirmSafe() {
        answerRiskCheck(RiskAnswers.SAFE)
        state.dismissAlert()
    }

    /** 확인 질문의 "도움 요청": 폰에 답을 보내고 위험상황으로 들어간다. */
    fun askForHelp() {
        answerRiskCheck(RiskAnswers.HELP)
        requestHelp()
    }

    /** 확인 질문에 답이 없이 시간이 다 됐다. 폰에 응답 없음을 보내고 위험상황으로 들어간다. */
    fun checkInTimedOut() {
        answerRiskCheck(RiskAnswers.NO_RESPONSE)
        requestHelp()
    }

    // 폰의 위험 확인 질문으로 띄운 확인 질문이면 답을 폰에 보낸다. 테스트로 띄운 질문은 AlertState가 응답을 만들지 않는다.
    // 상태를 바꾸기 전에 불러야 한다. 답한 뒤에는 질문의 이벤트 ID가 지워진다.
    private fun answerRiskCheck(answer: String) {
        state.alert.riskAnswer(answer, System.currentTimeMillis())?.let {
            WatchRiskAnswerSender.send(context, it)
        }
    }

    // 위험 확인 질문의 도움 요청·시간 초과. 보호자 알림은 위험 이벤트 확정으로 백엔드가 보내고, 폰에는 위험상황만 알린다.
    // 화면의 요청 시각과 보내는 SOS의 시각을 같은 값으로 맞춰야 폰의 답장(SOS_ACK)을 이 위험상황과 짝지을 수 있다.
    private fun requestHelp() {
        val now = System.currentTimeMillis()
        state.requestHelp(now)
        WatchSosSender.send(context, triggeredAt = now)
        markIfPhoneNotConnected(requestedAt = now)
    }

    // ---- SOS 확인 ----

    /**
     * SOS 버튼: 폰 SOS와 같이 확인을 거친다. 워치에 확인 화면을 띄우고 폰에도 같은 확인 창을 열어 달라고 한다.
     * 서버 발송은 폰만 한다. 확인 창 ID는 여기서 정한 시각이고, 폰은 그 값을 그대로 돌려준다.
     */
    fun requestSos() {
        if (state.sosBlocked) return
        val requestId = System.currentTimeMillis()
        state.openSosConfirm(requestId)
        WatchSosSender.sendRequest(context, SosRequestActions.OPEN, requestId)
    }

    /** SOS 확인 화면의 "취소": 폰에 취소를 알리고 확인 화면을 닫는다. */
    fun cancelSos() {
        val requestId = state.alert.sosRequestId
        WatchSosSender.sendRequest(context, SosRequestActions.CANCEL, requestId)
        state.closeSosConfirm(requestId)
    }

    /** SOS 확인 화면의 "SOS 전송": 폰에 전송을 요청하고, 폰의 발송 결과를 기다리는 위험상황 화면으로 간다. */
    fun sendSos() {
        val now = System.currentTimeMillis()
        WatchSosSender.sendRequest(context, SosRequestActions.SEND, state.alert.sosRequestId)
        state.sendSos(now)
        markIfPhoneNotConnected(requestedAt = now)
    }

    /** 요청 시각이 [requestedAt]인 SOS를 보낼 때 연결된 폰이 없었으면 위험상황 화면에 알린다. */
    private fun markIfPhoneNotConnected(requestedAt: Long) {
        WatchSosSender.checkPhoneConnected(context) { connected ->
            if (!connected) state.markSosNotConnected(requestedAt)
        }
    }

    // ---- 경로 이탈 확인 ----

    /**
     * 경로 이탈 질문의 답([answer]: RouteDeviationAnswers의 값)을 폰에 넘기고 워치 화면은 바로 닫는다.
     * 백엔드 전송·경로 재탐색은 폰이 기존대로 한다.
     */
    fun answerRouteDeviation(answer: String) {
        state.routeDeviation?.let {
            WatchRouteDeviationAnswerSender.send(context, it.questionId, answer)
        }
        state.closeRouteDeviation()
    }
}

@Composable
internal fun rememberWearAppActions(context: Context, state: WearAppState): WearAppActions =
    remember(context, state) { WearAppActions(context, state) }
