package com.example.safepath_test1.wear.presentation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.wear.compose.material.MaterialTheme
import com.example.safepath_test1.wear.comm.RiskAnswers
import com.example.safepath_test1.wear.comm.RouteDeviationAnswers
import com.example.safepath_test1.wear.comm.SosRequestActions
import com.example.safepath_test1.wear.sensors.WatchRiskAnswerSender
import com.example.safepath_test1.wear.sensors.WatchRouteDeviationAnswerSender
import com.example.safepath_test1.wear.sensors.WatchSosSender
import com.example.safepath_test1.wear.state.AlertStage
import com.example.safepath_test1.wear.state.CHECK_IN_COUNTDOWN_MS
import com.example.safepath_test1.wear.state.ROUTE_DEVIATION_COUNTDOWN_MS

/**
 * 워치 앱의 최상위 화면. 폰이 Wearable Data Layer(DataClient)로 보내는 길안내 상태·경로·지도 이미지·해제 신호를
 * 받아 보여 주고, 워치의 센서와 마이크 값을 폰으로 보낸다. MessageClient가 아니라 DataClient를 쓰는 이유는
 * 폰 쪽 WearMessenger.kt를 본다. 블루투스로 이미 짝지어진 폰만 값을 보낼 수 있어서 별도 페어링 화면은 없다.
 *
 * 상태는 [WearAppState], 센서·마이크·통신·타이머는 WearEffects.kt의 효과 함수, 화면은 MainScreen과
 * SafetyScreens의 화면들이 맡는다. 여기서는 그것들을 이어 붙인다.
 */
@Composable
fun WearApp() {
    val context = LocalContext.current
    val state = rememberWearAppState()

    // 위험 확인 질문의 도움 요청·시간 초과. 보호자 알림은 위험 이벤트 확정으로 백엔드가 보내고, 폰에는 위험상황만 알린다.
    // 화면의 요청 시각과 보내는 SOS의 시각을 같은 값으로 맞춰야 폰의 답장(SOS_ACK)을 이 위험상황과 짝지을 수 있다.
    val requestHelp: () -> Unit = {
        val now = System.currentTimeMillis()
        state.requestHelp(now)
        WatchSosSender.send(context, triggeredAt = now)
        WatchSosSender.checkPhoneConnected(context) { connected ->
            if (!connected) state.markSosNotConnected(now)
        }
    }

    // SOS 버튼: 폰 SOS와 같이 확인을 거친다. 워치에 확인 화면을 띄우고 폰에도 같은 확인 창을 열어 달라고 한다.
    // 서버 발송은 폰만 한다. 확인 창 ID는 여기서 정한 시각이고, 폰은 그 값을 그대로 돌려준다.
    val requestSos: () -> Unit = requestSos@{
        if (state.sosBlocked) return@requestSos
        val requestId = System.currentTimeMillis()
        state.openSosConfirm(requestId)
        WatchSosSender.sendRequest(context, SosRequestActions.OPEN, requestId)
    }

    // 경로 이탈 질문의 답을 폰에 넘기고 워치 화면은 바로 닫는다. 백엔드 전송·경로 재탐색은 폰이 기존대로 한다.
    val answerRouteDeviation: (String) -> Unit = { answer ->
        state.routeDeviation?.let {
            WatchRouteDeviationAnswerSender.send(context, it.questionId, answer)
        }
        state.closeRouteDeviation()
    }

    // 폰의 위험 확인 질문으로 띄운 확인 질문이면 답을 폰에 보낸다. 테스트로 띄운 질문은 AlertState가 응답을 만들지 않는다.
    // 상태를 바꾸기 전에 불러야 한다. 답한 뒤에는 질문의 이벤트 ID가 지워진다.
    val answerRiskCheck: (String) -> Unit = { answer ->
        state.alert.riskAnswer(answer, System.currentTimeMillis())?.let {
            WatchRiskAnswerSender.send(context, it)
        }
    }

    SensorEffect(context)
    // 길안내 중에만 마이크로 녹음하고, 길안내가 끝나면 바로 멈춘다.
    VoiceCaptureEffect(context, active = state.isNavigating)
    DataLayerEffect(context, state)
    StaleStatusEffect(state)
    // 경로 이탈 질문은 위험 감지 화면이 없을 때만 보여 준다(위험 쪽이 더 급하다).
    val routeDeviation = state.routeDeviation.takeIf { state.alert.stage == AlertStage.None }
    RouteDeviationEffect(state)
    // 확인 질문, SOS 확인, 경로 이탈 질문이 뜨면 진동하고 화면을 켜 둔다(폰에서 연 질문을 놓치지 않게).
    CheckInAlertEffect(
        context,
        active =
            state.alert.stage == AlertStage.CheckIn ||
                state.alert.stage == AlertStage.SosConfirm ||
                routeDeviation != null,
        startedAt =
            when {
                state.alert.stage == AlertStage.SosConfirm -> state.alert.sosRequestId
                state.alert.stage == AlertStage.CheckIn -> state.alert.checkInStartedAt
                else -> routeDeviation?.deadlineAt ?: 0L
            },
    )
    AlertEffects(
        state,
        onCheckInTimeout = {
            answerRiskCheck(RiskAnswers.NO_RESPONSE)
            requestHelp()
        },
    )

    MaterialTheme {
        Box(modifier = Modifier.fillMaxSize()) {
            when {
                state.alert.stage == AlertStage.CheckIn ->
                    CheckInScreen(
                        remainingMs = state.checkInRemainingMs,
                        totalMs = CHECK_IN_COUNTDOWN_MS,
                        cause = state.alert.riskCause,
                        onOkay = {
                            answerRiskCheck(RiskAnswers.SAFE)
                            state.dismissAlert()
                        },
                        onHelp = {
                            answerRiskCheck(RiskAnswers.HELP)
                            requestHelp()
                        },
                    )
                state.alert.stage == AlertStage.SosConfirm ->
                    SosConfirmScreen(
                        failed = state.alert.sosFailed,
                        onCancel = {
                            val requestId = state.alert.sosRequestId
                            WatchSosSender.sendRequest(context, SosRequestActions.CANCEL, requestId)
                            state.closeSosConfirm(requestId)
                        },
                        onSend = {
                            val now = System.currentTimeMillis()
                            WatchSosSender.sendRequest(
                                context,
                                SosRequestActions.SEND,
                                state.alert.sosRequestId,
                            )
                            state.sendSos(now)
                            WatchSosSender.checkPhoneConnected(context) { connected ->
                                if (!connected) state.markSosNotConnected(now)
                            }
                        },
                    )
                state.alert.showsAlertScreen ->
                    GuardianAlertedScreen(
                        requestedAt = state.alert.helpRequestedAt,
                        delivery = state.alert.delivery,
                        remainingMs =
                            state.alert.alertScreenRemainingMs(System.currentTimeMillis()),
                        onTestRelease = state::dismissAlert,
                    )
                routeDeviation != null ->
                    RouteDeviationScreen(
                        remainingMs = state.routeDeviationRemainingMs,
                        totalMs = ROUTE_DEVIATION_COUNTDOWN_MS,
                        onReroute = { answerRouteDeviation(RouteDeviationAnswers.REROUTE) },
                        onKeepRoute = { answerRouteDeviation(RouteDeviationAnswers.KEEP) },
                    )
                // 평소, 또는 위험상황 화면을 다 보여 준 뒤(위험상황 중에도 지도를 볼 수 있다).
                else -> {
                    val inAlert = state.alert.stage == AlertStage.Alerted
                    MainScreen(
                        status = state.status,
                        routeMap = state.routeMap,
                        mapBackground = state.mapBackground,
                        // 폰 SOS와 같이 확인 화면을 거친다(팀 결정으로 "바로 위험상황" 명세를 바꿨다).
                        onSos = requestSos,
                        // 이미 위험상황이면 다시 보낼 SOS가 없다.
                        sosEnabled = !state.sosBlocked && !inAlert,
                        // 폰에서 SOS가 보내졌거나(sosBlocked) 워치가 위험상황이면 배지를 빨간 "위험상황"으로.
                        danger = state.sosBlocked || inAlert,
                        // 테스트용. 폰의 실제 위험 확인 질문(RISK_CHECK)은 DataLayerEffect로 들어온다.
                        onShieldLongPress = { state.startCheckIn(System.currentTimeMillis()) },
                    )
                }
            }
        }
    }
}
