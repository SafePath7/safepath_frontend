package com.example.safepath_test1.wear.state

/** 확인 질문(UI-W3)에 응답이 없으면 보호자 알림으로 넘어가기까지의 시간. */
internal const val CHECK_IN_COUNTDOWN_MS = 30_000L

/** 폰·워치 시계가 조금 어긋나도 방금 한 해제 신호를 놓치지 않도록 두는 여유(ms). */
internal const val RELEASE_CLOCK_SKEW_MS = 5_000L

/**
 * SOS를 보낸 뒤 이 시간 안에 폰의 답장(SOS_ACK)이 없으면 아직 전달되지 않은 것으로 보여 준다.
 * 워치의 연결 목록은 연결이 막 끊긴 직후에도 폰을 "연결됨"으로 돌려줄 수 있어서, 실제 답장 여부로 한 번 더 확인한다.
 */
internal const val SOS_ACK_TIMEOUT_MS = 10_000L

/**
 * 폰의 위험 확인 질문(RISK_CHECK)을 띄워도 되는 최대 나이(ms).
 * 질문 시각에서 확인 질문 제한 시간이 지났으면 이미 응답 없음으로 처리됐어야 할 질문이라 띄우지 않는다.
 * 워치 연결이 끊겼다가 다시 이어지면 옛 질문이 늦게 오고, 앱을 켤 때도 Data Layer에 남은 마지막 질문이 다시 읽히기 때문이다.
 * 폰·워치 시계 차이를 [RELEASE_CLOCK_SKEW_MS]만큼 봐준다.
 */
internal const val RISK_CHECK_MAX_AGE_MS = CHECK_IN_COUNTDOWN_MS + RELEASE_CLOCK_SKEW_MS

/**
 * 폰이 연 SOS 확인 창(SOS_CONFIRM의 OPEN)을 띄워도 되는 최대 나이(ms).
 * 연결이 끊겼다가 늦게 온 값이나 앱을 켤 때 남아 있던 옛 값으로 확인 화면을 띄우지 않기 위해서다.
 */
internal const val SOS_CONFIRM_MAX_AGE_MS = 60_000L

/**
 * 위험상황 화면("보호자에게 알렸어요")을 보여 주는 시간(ms). 테두리가 이 시간 동안 줄어들고, 다 되면 길안내 화면으로
 * 돌아간다. 위험상황은 해제 신호가 올 때까지 이어지고, 길안내 화면의 상태 배지가 "위험상황"으로 보여 준다.
 */
internal const val ALERT_SCREEN_MS = 5_000L

/**
 * 위험 감지 흐름: 평소(길안내) → 확인 질문(UI-W3) → 보호자 알림(UI-W4).
 * SOS 버튼은 폰 SOS와 같이 확인([SosConfirm])을 거쳐 보호자 알림으로 간다.
 */
internal enum class AlertStage {
    None,
    CheckIn,
    SosConfirm,
    Alerted,
}

/**
 * 위험상황(SOS)이 휴대폰까지 전달됐는지. 워치는 폰의 답장(SOS_ACK)이 와야 [Delivered]로 본다.
 */
internal enum class SosDelivery {
    /** 보냈고 폰의 답장을 기다리는 중. */
    Sending,

    /** 폰이 받았다고 답장했다. */
    Delivered,

    /**
     * 보낼 때 연결된 폰이 없었거나 [SOS_ACK_TIMEOUT_MS] 안에 답장이 없었다.
     * SOS는 워치에 남아 있다가 연결되면 넘어가고, 그때 답장이 오면 [Delivered]가 된다.
     */
    NotConnected,
}

/**
 * 위험 감지 흐름의 현재 상태. 값만 들고 있고, 바뀔 때마다 새 값을 돌려주는 함수로만 전이한다.
 * SOS 전송 같은 부작용은 여기서 하지 않는다. 호출하는 쪽(WearApp)이 [requestHelp]를 부를 때 함께 한다.
 */
internal data class AlertState(
    val stage: AlertStage = AlertStage.None,
    /** 확인 질문이 시작된 시각(ms). 남은 시간 계산에 쓴다. */
    val checkInStartedAt: Long = 0L,
    /** 도움을 요청한 시각(ms). 위험상황 화면의 "요청 시각", 해제 신호 비교, 폰 답장 구분에 쓴다. */
    val helpRequestedAt: Long = 0L,
    /** 이번 위험상황이 폰까지 전달됐는지. */
    val delivery: SosDelivery = SosDelivery.Sending,
    /** 지금 확인 질문이 폰의 어느 위험 이벤트에 대한 것인지. 방패 길게 누르기(테스트)로 띄웠으면 null이다. */
    val riskEventId: String? = null,
    /** 마지막으로 띄운 위험 이벤트. 같은 질문이 두 번 와도(리스너와 기존 값 읽기) 다시 띄우지 않게 기억한다. */
    val lastRiskEventId: String? = null,
    /**
     * 지금(또는 마지막) SOS 확인 창의 ID. 폰과 같은 확인 창인지 맞추는 데 쓰고, 0이면 아직 없음.
     * 닫힌 뒤에도 남겨 두어 같은 확인 창이 다시 와도 또 띄우지 않는다.
     */
    val sosRequestId: Long = 0L,
    /** SOS 확인 화면에 "보내지 못했어요"를 보여 줄지. 폰의 서버 발송이 실패해 다시 물을 때 켜진다. */
    val sosFailed: Boolean = false,
    /** 이번 위험상황의 화면([ALERT_SCREEN_MS])을 다 보여 주고 길안내로 돌아갔는지. 위험상황에 새로 들어가면 false다. */
    val alertScreenClosed: Boolean = false,
    /** 지금 확인 질문의 위험 원인. 테스트로 띄웠거나 폰이 모르는 종류를 보냈으면 null이다. */
    val riskCause: RiskCause? = null,
) {
    /** 위험상황 화면을 보여 줄 차례인지. 위험상황에 들어간 뒤 [ALERT_SCREEN_MS] 동안만 true다. */
    val showsAlertScreen: Boolean
        get() = stage == AlertStage.Alerted && !alertScreenClosed

    /** 위험상황 화면을 보여 줄 남은 시간(ms). [ALERT_SCREEN_MS]를 넘거나 0보다 작아지지 않는다. */
    fun alertScreenRemainingMs(now: Long): Long =
        (helpRequestedAt + ALERT_SCREEN_MS - now).coerceIn(0L, ALERT_SCREEN_MS)

    /** 확인 질문을 시작한다. 방패 길게 누르기(테스트용)로 호출된다. 폰의 질문은 [receiveRiskCheck]로 들어온다. */
    fun startCheckIn(now: Long): AlertState =
        copy(
            stage = AlertStage.CheckIn,
            checkInStartedAt = now,
            riskEventId = null,
            riskCause = null,
        )

    /**
     * 폰의 위험 확인 질문(이벤트 [eventId], 질문 시각 [requestedAt])을 받아 확인 질문을 띄운다.
     * [riskType]은 화면에 보여 줄 위험 원인([RiskCause])으로 바꿔 둔다.
     * 평소 상태가 아니거나(이미 질문 중이거나 위험상황), 이미 띄운 이벤트이거나, 오래된 질문이면 그대로 둔다.
     * 남은 시간은 질문 시각이 아니라 워치에 띄운 [now]부터 센다. 앱을 여느라 늦어져도 사용자가 답할 시간을 다 주기 위해서다.
     */
    fun receiveRiskCheck(
        eventId: String,
        requestedAt: Long,
        now: Long,
        riskType: String = "",
    ): AlertState =
        if (
            stage == AlertStage.None &&
                eventId.isNotBlank() &&
                eventId != lastRiskEventId &&
                isRiskCheckFresh(requestedAt, now)
        ) {
            copy(
                stage = AlertStage.CheckIn,
                checkInStartedAt = now,
                riskEventId = eventId,
                lastRiskEventId = eventId,
                riskCause = riskCauseOf(riskType),
            )
        } else {
            this
        }

    /**
     * 지금 확인 질문에 [answer](RiskAnswers의 값)로 답할 때 폰에 보낼 응답. 폰의 질문으로 띄운 확인 질문일 때만 있고,
     * 테스트로 띄웠거나 확인 질문 중이 아니면 null이다. 상태는 바꾸지 않는다. 호출하는 쪽이 보낸 뒤 [dismiss]나 [requestHelp]를 부른다.
     */
    fun riskAnswer(answer: String, now: Long): RiskAnswer? {
        val eventId = riskEventId ?: return null
        return if (stage == AlertStage.CheckIn) RiskAnswer(eventId, answer, now) else null
    }

    /** "괜찮아요"나 해제로 평소 화면으로 돌아간다. */
    fun dismiss(): AlertState = copy(stage = AlertStage.None, riskEventId = null, riskCause = null)

    /** 도움 요청, SOS, 확인 질문 시간 초과 중 하나로 위험상황 단계에 들어간다. */
    fun requestHelp(now: Long): AlertState =
        copy(
            stage = AlertStage.Alerted,
            helpRequestedAt = now,
            delivery = SosDelivery.Sending,
            riskEventId = null,
            alertScreenClosed = false,
        )

    /**
     * 요청 시각이 [requestedAt]인 위험상황의 화면을 닫고 길안내로 돌아간다. 위험상황 자체는 그대로다.
     * 그 사이 다른 위험상황으로 바뀌었으면 그대로 둔다.
     */
    fun closeAlertScreen(requestedAt: Long): AlertState =
        if (stage == AlertStage.Alerted && helpRequestedAt == requestedAt) {
            copy(alertScreenClosed = true)
        } else {
            this
        }

    /**
     * 요청 시각이 [requestedAt]인 SOS를 보낼 때 연결된 폰이 없었다. 지금 위험상황의 것이고 아직 답장이 오지 않았을 때만 바꾼다.
     * (연결 확인보다 답장이 먼저 오는 경우 전달됨을 덮지 않는다.)
     */
    fun markNotConnected(requestedAt: Long): AlertState =
        if (
            stage == AlertStage.Alerted &&
                helpRequestedAt == requestedAt &&
                delivery == SosDelivery.Sending
        ) {
            copy(delivery = SosDelivery.NotConnected)
        } else {
            this
        }

    /**
     * 보낸 지 [SOS_ACK_TIMEOUT_MS]가 지나도록 답장이 없으면 아직 전달되지 않은 것으로 바꾼다.
     * 이미 전달됐거나 위험상황이 아니면 그대로 둔다.
     */
    fun ackOverdue(now: Long): AlertState =
        if (now - helpRequestedAt >= SOS_ACK_TIMEOUT_MS) markNotConnected(helpRequestedAt) else this

    /** 폰의 답장([triggeredAt])이 지금 위험상황의 SOS에 대한 것이면 전달됨으로 바꾼다. 옛 SOS의 답장은 무시한다. */
    fun acknowledgedBy(triggeredAt: Long): AlertState =
        if (stage == AlertStage.Alerted && triggeredAt > 0L && triggeredAt == helpRequestedAt) {
            copy(delivery = SosDelivery.Delivered)
        } else {
            this
        }

    /**
     * 폰이 보낸 해제 신호([releaseSignalAt])가 이 위험상황의 것이면 평소 화면으로 돌아간다.
     * 위험상황이 아닐 때나 옛 위험상황의 낡은 신호는 무시한다.
     */
    fun releasedBy(releaseSignalAt: Long): AlertState =
        if (stage == AlertStage.Alerted && shouldReleaseAlert(releaseSignalAt, helpRequestedAt)) {
            dismiss()
        } else {
            this
        }

    /**
     * SOS 확인 창 [requestId]를 띄운다. 워치 SOS 버튼(워치가 연 창)과 폰의 OPEN(폰이 연 창) 모두 이 함수로 들어온다.
     * 평소 상태가 아니거나 이미 띄운 확인 창이면 그대로 둔다.
     */
    fun openSosConfirm(requestId: Long): AlertState =
        if (stage == AlertStage.None && requestId > 0L && requestId != sosRequestId) {
            copy(
                stage = AlertStage.SosConfirm,
                sosRequestId = requestId,
                sosFailed = false,
                riskEventId = null,
            )
        } else {
            this
        }

    /** 확인 창 [requestId]가 보내지 않고 닫혔다(워치나 폰에서 취소). 다른 확인 창의 신호면 무시한다. */
    fun closeSosConfirm(requestId: Long): AlertState =
        if (stage == AlertStage.SosConfirm && requestId == sosRequestId) {
            copy(stage = AlertStage.None, sosFailed = false)
        } else {
            this
        }

    /** 워치에서 "SOS 전송"을 눌렀다. 폰의 결과(SENT/FAILED)를 기다리는 위험상황 화면으로 간다. */
    fun sendSos(now: Long): AlertState =
        if (stage == AlertStage.SosConfirm) {
            copy(
                stage = AlertStage.Alerted,
                helpRequestedAt = now,
                delivery = SosDelivery.Sending,
                sosFailed = false,
                alertScreenClosed = false,
            )
        } else {
            this
        }

    /**
     * 폰이 확인 창 [requestId]의 서버 발송 결과를 보냈다. 성공이면 "보호자에게 알렸어요"로,
     * 실패면 확인 화면으로 돌아가 다시 보낼 수 있게 한다. 다른 확인 창의 결과는 무시한다.
     */
    fun sosResult(requestId: Long, sent: Boolean, now: Long): AlertState {
        if (requestId <= 0L || requestId != sosRequestId) return this
        if (stage != AlertStage.SosConfirm && stage != AlertStage.Alerted) return this
        if (!sent) return copy(stage = AlertStage.SosConfirm, sosFailed = true)
        val requestedAt = if (stage == AlertStage.Alerted) helpRequestedAt else now
        return copy(
            stage = AlertStage.Alerted,
            helpRequestedAt = requestedAt,
            delivery = SosDelivery.Delivered,
            sosFailed = false,
            // 워치가 보낸 SOS는 이미 위험상황이라 보던 화면 상태를 그대로 두고, 폰에서 보낸 SOS면 화면을 새로 보여 준다.
            alertScreenClosed = stage == AlertStage.Alerted && alertScreenClosed,
        )
    }

    /** 확인 질문의 남은 시간(ms). 0 이하면 시간이 다 된 것이다. */
    fun checkInRemainingMs(now: Long): Long = CHECK_IN_COUNTDOWN_MS - (now - checkInStartedAt)
}

/** 이 위험상황(요청 시각 [alertRequestedAt]) 이후에 온 해제 신호인지. 옛 위험상황의 낡은 신호는 무시한다. */
internal fun shouldReleaseAlert(releaseSignalAt: Long, alertRequestedAt: Long): Boolean =
    releaseSignalAt > 0L && releaseSignalAt >= alertRequestedAt - RELEASE_CLOCK_SKEW_MS

/**
 * 질문 시각이 [requestedAt]인 위험 확인 질문을 지금([now]) 띄워도 되는지. 시각이 없거나 [RISK_CHECK_MAX_AGE_MS]보다 오래됐으면 띄우지 않는다.
 * 폰 시계가 조금 빨라 질문 시각이 미래여도 띄운다.
 */
internal fun isRiskCheckFresh(requestedAt: Long, now: Long): Boolean =
    requestedAt > 0L && now - requestedAt <= RISK_CHECK_MAX_AGE_MS

/**
 * 시각이 [updatedAt]인 폰의 SOS 확인 창을 지금([now]) 띄워도 되는지. 시각이 없거나 [SOS_CONFIRM_MAX_AGE_MS]보다
 * 오래됐으면 띄우지 않는다.
 */
internal fun isSosConfirmFresh(updatedAt: Long, now: Long): Boolean =
    updatedAt > 0L && now - updatedAt <= SOS_CONFIRM_MAX_AGE_MS

/** 폰에 보낼 위험 확인 질문의 응답. [answer]는 RiskAnswers의 값이다. */
internal data class RiskAnswer(
    val eventId: String,
    val answer: String,
    val answeredAt: Long,
)
