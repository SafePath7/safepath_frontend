package com.example.safepath_test1.wear.presentation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.safepath_test1.wear.comm.MapImage
import com.example.safepath_test1.wear.comm.RiskCheck
import com.example.safepath_test1.wear.comm.RouteDeviationCheck
import com.example.safepath_test1.wear.comm.RouteDeviationStates
import com.example.safepath_test1.wear.comm.SosConfirm
import com.example.safepath_test1.wear.comm.SosConfirmStates
import com.example.safepath_test1.wear.comm.StatusUpdate
import com.example.safepath_test1.wear.state.AlertState
import com.example.safepath_test1.wear.state.CHECK_IN_COUNTDOWN_MS
import com.example.safepath_test1.wear.state.ROUTE_DEVIATION_COUNTDOWN_MS
import com.example.safepath_test1.wear.state.RouteDeviationPrompt
import com.example.safepath_test1.wear.state.RouteMapState
import com.example.safepath_test1.wear.state.RouteStatus
import com.example.safepath_test1.wear.state.isRouteDeviationOpen
import com.example.safepath_test1.wear.state.isStatusStale
import com.example.safepath_test1.wear.state.statusOrStale

/**
 * 워치 화면이 읽는 상태를 한 곳에 모은 것. 폰에서 받은 길안내 상태·경로·지도, 위험 감지 흐름(AlertState), 해제 신호가 들어 있고,
 * 값이 바뀌는 길은 아래 함수들뿐이다. 센서 전송, 마이크, 통신처럼 부작용이 있는 일은 여기서 하지 않고
 * 효과 함수(*Effect)와 [WearAppActions]가 한다. 그래서 화면 없이 단위 테스트할 수 있다.
 */
@Stable
internal class WearAppState {
    var status: RouteStatus by mutableStateOf<RouteStatus>(RouteStatus.Idle)
        private set

    var routeMap: RouteMapState? by mutableStateOf<RouteMapState?>(null)
        private set

    var mapBackground: MapBackground? by mutableStateOf<MapBackground?>(null)
        private set

    /** 폰이 마지막으로 보낸 위험상황 해제 신호의 시각(ms). 0이면 아직 없음. */
    var releaseSignalAt: Long by mutableStateOf(0L)
        private set

    var alert: AlertState by mutableStateOf(AlertState())
        private set

    /** 폰의 SOS 버튼이 막혀 있는지. 이번 귀가에서 위험이 확정되면 워치 SOS 버튼도 같이 막는다. */
    var sosBlocked: Boolean by mutableStateOf(false)
        private set

    /** 지금 띄운 경로 이탈 확인 질문(명세 W-03). 없으면 null이다. 위험 감지 화면이 떠 있으면 그 뒤에 보여 준다. */
    var routeDeviation: RouteDeviationPrompt? by mutableStateOf(null)
        private set

    /** 경로 이탈 질문 화면이 보여 줄 남은 시간(ms). */
    var routeDeviationRemainingMs: Long by mutableStateOf(ROUTE_DEVIATION_COUNTDOWN_MS)
        private set

    /** 마지막으로 띄운 경로 이탈 질문. 닫힌 질문이 다시 와도(기존 값 읽기 등) 또 띄우지 않게 기억한다. */
    private var lastRouteDeviationId: String? = null

    /** 확인 질문 화면이 보여 줄 남은 시간(ms). */
    var checkInRemainingMs: Long by mutableStateOf(CHECK_IN_COUNTDOWN_MS)
        private set

    /** 폰이 마지막으로 보낸 상태의 시각(ms). 화면에 쓰지 않아서 상태 값이 아니다. */
    private var lastReceivedAt = 0L

    /** 길안내 중이면 마이크를 켜고 지도를 보여 준다. */
    val isNavigating: Boolean
        get() = status is RouteStatus.Found

    // ---- 폰에서 받은 값 ----

    fun onStatus(update: StatusUpdate, now: Long = System.currentTimeMillis()) {
        lastReceivedAt = update.updatedAt
        status = statusOrStale(update.status, update.updatedAt, now)
        routeMap = update.routeMap
    }

    fun onMapImage(image: MapImage) {
        mapBackground = image.toBackground()
    }

    fun onRelease(signalAt: Long) {
        releaseSignalAt = signalAt
    }

    /** 폰에서 마지막으로 받은 값이 너무 오래됐으면 연결 끊김으로 바꾼다. 아직 아무것도 못 받았으면 그대로 둔다. */
    fun markStaleIfNeeded(now: Long = System.currentTimeMillis()) {
        if (
            lastReceivedAt > 0 &&
                isStatusStale(lastReceivedAt, now) &&
                status !is RouteStatus.Stale
        ) {
            status = RouteStatus.Stale
        }
    }

    // ---- 위험 감지 흐름 ----

    fun startCheckIn(now: Long) {
        checkInRemainingMs = CHECK_IN_COUNTDOWN_MS
        alert = alert.startCheckIn(now)
    }

    /** 폰의 위험 확인 질문. 띄울 수 있는 질문이면 확인 질문을 시작하고 true를 돌려준다(띄우지 않는 경우는 AlertState 참고). */
    fun onRiskCheck(check: RiskCheck, now: Long = System.currentTimeMillis()): Boolean {
        val next = alert.receiveRiskCheck(check.eventId, check.requestedAt, now, check.riskType)
        if (next == alert) return false
        checkInRemainingMs = CHECK_IN_COUNTDOWN_MS
        alert = next
        return true
    }

    fun showCheckInRemaining(remainingMs: Long) {
        checkInRemainingMs = remainingMs
    }

    fun requestHelp(now: Long) {
        alert = alert.requestHelp(now)
    }

    fun dismissAlert() {
        alert = alert.dismiss()
    }

    /** 위험상황 화면을 다 보여 줬다. 길안내 화면으로 돌아가고 위험상황은 이어진다. */
    fun closeAlertScreen(requestedAt: Long) {
        alert = alert.closeAlertScreen(requestedAt)
    }

    /** 폰이 SOS를 받았다는 답장. 지금 위험상황의 것이면 전달됨으로 바꾼다. */
    fun onSosAck(triggeredAt: Long) {
        alert = alert.acknowledgedBy(triggeredAt)
    }

    /** 요청 시각이 [requestedAt]인 SOS를 보낼 때 연결된 폰이 없었다. */
    fun markSosNotConnected(requestedAt: Long) {
        alert = alert.markNotConnected(requestedAt)
    }

    /** 보낸 지 오래됐는데 답장이 없으면 아직 전달되지 않은 것으로 바꾼다. */
    fun checkSosAckOverdue(now: Long = System.currentTimeMillis()) {
        alert = alert.ackOverdue(now)
    }

    // ---- SOS 확인 (폰 SOS 확인 창과 같은 흐름) ----

    /** SOS 확인 화면을 띄운다. 워치 SOS 버튼은 여기에 새 [requestId]를 넣고 폰에도 열기를 요청한다. */
    fun openSosConfirm(requestId: Long) {
        alert = alert.openSosConfirm(requestId)
    }

    /** 확인 화면을 보내지 않고 닫는다(워치에서 취소). */
    fun closeSosConfirm(requestId: Long) {
        alert = alert.closeSosConfirm(requestId)
    }

    /** 워치에서 "SOS 전송"을 눌렀다. 폰의 발송 결과를 기다린다. */
    fun sendSos(now: Long) {
        alert = alert.sendSos(now)
    }

    /** 폰이 보낸 SOS 확인 창의 상태. 열림·닫힘·발송됨·실패를 워치 화면에 맞춘다. */
    fun onSosConfirm(confirm: SosConfirm, now: Long = System.currentTimeMillis()) {
        sosBlocked = confirm.blocked
        alert =
            when (confirm.state) {
                SosConfirmStates.OPEN -> alert.openSosConfirm(confirm.requestId)
                SosConfirmStates.CLOSED -> alert.closeSosConfirm(confirm.requestId)
                SosConfirmStates.SENT -> alert.sosResult(confirm.requestId, true, now)
                SosConfirmStates.FAILED -> alert.sosResult(confirm.requestId, false, now)
                else -> alert
            }
    }

    // ---- 경로 이탈 확인 (폰 화면을 따라 뜨고 닫힌다) ----

    /** 폰의 경로 이탈 질문. 열림이면 띄우고(이미 띄운 질문·마감 지난 질문은 무시), 닫힘이면 같은 질문일 때 닫는다. */
    fun onRouteDeviationCheck(check: RouteDeviationCheck, now: Long = System.currentTimeMillis()) {
        when (check.state) {
            RouteDeviationStates.OPEN -> {
                if (check.questionId.isBlank() || check.questionId == lastRouteDeviationId) return
                if (!isRouteDeviationOpen(check.deadlineAt, now)) return
                lastRouteDeviationId = check.questionId
                val prompt = RouteDeviationPrompt(check.questionId, check.deadlineAt)
                routeDeviationRemainingMs = prompt.remainingMs(now)
                routeDeviation = prompt
            }
            RouteDeviationStates.CLOSED ->
                if (routeDeviation?.questionId == check.questionId) routeDeviation = null
        }
    }

    fun showRouteDeviationRemaining(remainingMs: Long) {
        routeDeviationRemainingMs = remainingMs
    }

    /** 워치에서 답했거나 시간이 다 돼 질문 화면을 닫는다. 시간 초과 답은 폰이 보낸다. */
    fun closeRouteDeviation() {
        routeDeviation = null
    }

    /** 폰의 해제 신호가 이 위험상황의 것이면 평소 화면으로 돌아간다. */
    fun releaseIfSignalled() {
        alert = alert.releasedBy(releaseSignalAt)
    }
}

@Composable
internal fun rememberWearAppState(): WearAppState = remember { WearAppState() }
