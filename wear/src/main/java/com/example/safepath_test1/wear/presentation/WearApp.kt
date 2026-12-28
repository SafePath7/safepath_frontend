package com.example.safepath_test1.wear.presentation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.wear.compose.material.MaterialTheme
import com.example.safepath_test1.wear.comm.RouteDeviationAnswers
import com.example.safepath_test1.wear.state.AlertStage
import com.example.safepath_test1.wear.state.AlertState
import com.example.safepath_test1.wear.state.CHECK_IN_COUNTDOWN_MS
import com.example.safepath_test1.wear.state.ROUTE_DEVIATION_COUNTDOWN_MS
import com.example.safepath_test1.wear.state.RouteDeviationPrompt

/**
 * 워치 앱의 최상위 화면. 폰이 Wearable Data Layer(DataClient)로 보내는 길안내 상태·경로·지도 이미지·해제 신호를
 * 받아 보여 주고, 워치의 센서와 마이크 값을 폰으로 보낸다. MessageClient가 아니라 DataClient를 쓰는 이유는
 * 폰 쪽 WearMessenger.kt를 본다. 블루투스로 이미 짝지어진 폰만 값을 보낼 수 있어서 별도 페어링 화면은 없다.
 *
 * 상태는 [WearAppState], 버튼과 타이머의 동작은 [WearAppActions], 센서·마이크·통신·타이머는 효과 함수(*Effect),
 * 화면은 MainScreen과 SafetyScreens의 화면들이 맡는다. 여기서는 그것들을 이어 붙인다.
 * 효과 함수는 화면 코드와 떼어 놓은 부작용이고, 화면이 사라지면 각자 스스로 정리된다.
 */
@Composable
internal fun WearApp() {
    val context = LocalContext.current
    val state = rememberWearAppState()
    val actions = rememberWearAppActions(context, state)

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
        active = isPromptShown(state.alert, routeDeviation),
        startedAt = promptStartedAt(state.alert, routeDeviation),
    )
    AlertEffects(state, onCheckInTimeout = actions::checkInTimedOut)

    MaterialTheme {
        Box(modifier = Modifier.fillMaxSize()) { WearAppScreen(state, actions, routeDeviation) }
    }
}

/**
 * 지금 보여 줄 화면을 고른다. 급한 순서대로 확인 질문 → SOS 확인 → 위험상황(5초) → 경로 이탈 질문 → 평소 화면이다.
 * [routeDeviation]은 위험 감지 화면이 없을 때만 넘어온다.
 */
@Composable
private fun WearAppScreen(
    state: WearAppState,
    actions: WearAppActions,
    routeDeviation: RouteDeviationPrompt?,
) {
    when {
        state.alert.stage == AlertStage.CheckIn ->
            CheckInScreen(
                remainingMs = state.checkInRemainingMs,
                totalMs = CHECK_IN_COUNTDOWN_MS,
                cause = state.alert.riskCause,
                onOkay = actions::confirmSafe,
                onHelp = actions::askForHelp,
            )
        state.alert.stage == AlertStage.SosConfirm ->
            SosConfirmScreen(
                failed = state.alert.sosFailed,
                onCancel = actions::cancelSos,
                onSend = actions::sendSos,
            )
        state.alert.showsAlertScreen ->
            GuardianAlertedScreen(
                requestedAt = state.alert.helpRequestedAt,
                delivery = state.alert.delivery,
                remainingMs = state.alert.alertScreenRemainingMs(System.currentTimeMillis()),
                onTestRelease = state::dismissAlert,
            )
        routeDeviation != null ->
            RouteDeviationScreen(
                remainingMs = state.routeDeviationRemainingMs,
                totalMs = ROUTE_DEVIATION_COUNTDOWN_MS,
                onReroute = { actions.answerRouteDeviation(RouteDeviationAnswers.REROUTE) },
                onKeepRoute = { actions.answerRouteDeviation(RouteDeviationAnswers.KEEP) },
            )
        // 평소, 또는 위험상황 화면을 다 보여 준 뒤(위험상황 중에도 지도를 볼 수 있다).
        else -> {
            val inAlert = state.alert.stage == AlertStage.Alerted
            MainScreen(
                status = state.status,
                routeMap = state.routeMap,
                mapBackground = state.mapBackground,
                // 폰 SOS와 같이 확인 화면을 거친다(팀 결정으로 "바로 위험상황" 명세를 바꿨다).
                onSos = actions::requestSos,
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

/** 진동하고 화면을 켜 둘 질문(확인 질문, SOS 확인, 경로 이탈 질문)이 떠 있는지. */
private fun isPromptShown(alert: AlertState, routeDeviation: RouteDeviationPrompt?): Boolean =
    alert.stage == AlertStage.CheckIn ||
        alert.stage == AlertStage.SosConfirm ||
        routeDeviation != null

/** 지금 떠 있는 질문을 구분하는 값. 질문이 바뀌면 값도 바뀌어 진동과 화면 켜기를 다시 한다. */
private fun promptStartedAt(alert: AlertState, routeDeviation: RouteDeviationPrompt?): Long =
    when {
        alert.stage == AlertStage.SosConfirm -> alert.sosRequestId
        alert.stage == AlertStage.CheckIn -> alert.checkInStartedAt
        else -> routeDeviation?.deadlineAt ?: 0L
    }
