package com.example.safepath_test1.wear.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertFlowTest {
    @Test
    fun newState_startsInTheNormalStage() {
        assertEquals(AlertStage.None, AlertState().stage)
    }

    @Test
    fun startCheckIn_entersCheckInAndRemembersWhen() {
        val state = AlertState().startCheckIn(now = 1_000L)
        assertEquals(AlertStage.CheckIn, state.stage)
        assertEquals(1_000L, state.checkInStartedAt)
    }

    @Test
    fun checkInRemainingMs_countsDownAndExpires() {
        val state = AlertState().startCheckIn(now = 1_000L)
        assertEquals(CHECK_IN_COUNTDOWN_MS, state.checkInRemainingMs(now = 1_000L))
        assertEquals(CHECK_IN_COUNTDOWN_MS - 10_000L, state.checkInRemainingMs(now = 11_000L))
        assertTrue(state.checkInRemainingMs(now = 1_000L + CHECK_IN_COUNTDOWN_MS) <= 0L)
    }

    @Test
    fun okay_returnsToNormal() {
        val state = AlertState().startCheckIn(1_000L).dismiss()
        assertEquals(AlertStage.None, state.stage)
    }

    @Test
    fun requestHelp_entersAlertedAndRemembersWhen() {
        val fromCheckIn = AlertState().startCheckIn(1_000L).requestHelp(now = 5_000L)
        assertEquals(AlertStage.Alerted, fromCheckIn.stage)
        assertEquals(5_000L, fromCheckIn.helpRequestedAt)

        // SOS는 어느 상태에서든 바로 위험상황으로 간다(명세).
        val fromNormal = AlertState().requestHelp(now = 7_000L)
        assertEquals(AlertStage.Alerted, fromNormal.stage)
        assertEquals(7_000L, fromNormal.helpRequestedAt)
    }

    @Test
    fun releaseSignalAfterTheRequest_closesTheAlert() {
        val alerted = AlertState().requestHelp(now = 100_000L)
        assertEquals(AlertStage.None, alerted.releasedBy(releaseSignalAt = 100_500L).stage)
    }

    @Test
    fun releaseSignalWithinTheClockSkew_stillCloses_butOlderOnesDoNot() {
        val alerted = AlertState().requestHelp(now = 100_000L)
        assertEquals(AlertStage.None, alerted.releasedBy(100_000L - RELEASE_CLOCK_SKEW_MS).stage)
        assertEquals(
            AlertStage.Alerted,
            alerted.releasedBy(100_000L - RELEASE_CLOCK_SKEW_MS - 1).stage,
        )
    }

    @Test
    fun missingReleaseSignal_isIgnored() {
        val alerted = AlertState().requestHelp(now = 100_000L)
        assertEquals(AlertStage.Alerted, alerted.releasedBy(releaseSignalAt = 0L).stage)
    }

    @Test
    fun releaseSignal_isIgnoredOutsideTheAlertedStage() {
        val checkIn = AlertState().startCheckIn(now = 100_000L)
        assertEquals(AlertStage.CheckIn, checkIn.releasedBy(200_000L).stage)
        val normal = AlertState()
        assertEquals(AlertStage.None, normal.releasedBy(200_000L).stage)
    }

    @Test
    fun requestHelp_startsAsSending() {
        assertEquals(SosDelivery.Sending, AlertState().requestHelp(now = 100_000L).delivery)
    }

    @Test
    fun matchingAck_marksDelivered_butOtherAcksAreIgnored() {
        val alerted = AlertState().requestHelp(now = 100_000L)
        assertEquals(SosDelivery.Delivered, alerted.acknowledgedBy(triggeredAt = 100_000L).delivery)
        // 예전 SOS의 답장, 값이 빠진 답장은 지금 위험상황을 바꾸지 않는다.
        assertEquals(SosDelivery.Sending, alerted.acknowledgedBy(triggeredAt = 90_000L).delivery)
        assertEquals(SosDelivery.Sending, alerted.acknowledgedBy(triggeredAt = 0L).delivery)
    }

    @Test
    fun ack_isIgnoredOutsideTheAlertedStage() {
        val dismissed = AlertState().requestHelp(now = 100_000L).dismiss()
        assertEquals(AlertStage.None, dismissed.acknowledgedBy(100_000L).stage)
        assertEquals(SosDelivery.Sending, dismissed.acknowledgedBy(100_000L).delivery)
    }

    @Test
    fun notConnected_appliesOnlyToTheCurrentRequestStillSending() {
        val alerted = AlertState().requestHelp(now = 100_000L)
        assertEquals(
            SosDelivery.NotConnected,
            alerted.markNotConnected(requestedAt = 100_000L).delivery,
        )
        // 다른 요청의 연결 확인 결과는 무시한다.
        assertEquals(SosDelivery.Sending, alerted.markNotConnected(requestedAt = 90_000L).delivery)
        // 답장이 먼저 왔으면 전달됨을 덮지 않는다.
        val delivered = alerted.acknowledgedBy(100_000L)
        assertEquals(SosDelivery.Delivered, delivered.markNotConnected(100_000L).delivery)
    }

    @Test
    fun ackAfterNotConnected_marksDelivered() {
        val notConnected = AlertState().requestHelp(now = 100_000L).markNotConnected(100_000L)
        assertEquals(SosDelivery.Delivered, notConnected.acknowledgedBy(100_000L).delivery)
    }

    @Test
    fun ackOverdue_marksNotConnectedOnlyAfterTheTimeout() {
        val alerted = AlertState().requestHelp(now = 100_000L)
        val beforeTimeout = alerted.ackOverdue(now = 100_000L + SOS_ACK_TIMEOUT_MS - 1)
        val atTimeout = alerted.ackOverdue(now = 100_000L + SOS_ACK_TIMEOUT_MS)
        assertEquals(SosDelivery.Sending, beforeTimeout.delivery)
        assertEquals(SosDelivery.NotConnected, atTimeout.delivery)
    }

    @Test
    fun ackOverdue_keepsDeliveredAndIgnoresOtherStages() {
        val late = 100_000L + SOS_ACK_TIMEOUT_MS * 3
        val delivered = AlertState().requestHelp(now = 100_000L).acknowledgedBy(100_000L)
        assertEquals(SosDelivery.Delivered, delivered.ackOverdue(late).delivery)
        val dismissed = AlertState().requestHelp(now = 100_000L).dismiss()
        assertEquals(SosDelivery.Sending, dismissed.ackOverdue(late).delivery)
    }

    @Test
    fun newRequest_resetsDelivery() {
        val delivered = AlertState().requestHelp(now = 100_000L).acknowledgedBy(100_000L)
        val again = delivered.dismiss().requestHelp(now = 200_000L)
        assertEquals(SosDelivery.Sending, again.delivery)
        assertEquals(200_000L, again.helpRequestedAt)
    }

    @Test
    fun shouldReleaseAlert_rules() {
        assertFalse(shouldReleaseAlert(releaseSignalAt = 0L, alertRequestedAt = 0L))
        assertTrue(shouldReleaseAlert(releaseSignalAt = 1L, alertRequestedAt = 0L))
        assertFalse(shouldReleaseAlert(releaseSignalAt = 10_000L, alertRequestedAt = 20_000L))
    }

    @Test
    fun receiveRiskCheck_entersCheckInFromNowWithTheEvent() {
        val state = AlertState().receiveRiskCheck("ev-1", requestedAt = 100_000L, now = 102_000L)
        assertEquals(AlertStage.CheckIn, state.stage)
        assertEquals(102_000L, state.checkInStartedAt)
        assertEquals("ev-1", state.riskEventId)
    }

    @Test
    fun receiveRiskCheck_ignoresWhileCheckingInOrAlerted() {
        val checkingIn = AlertState().receiveRiskCheck("ev-1", 100_000L, 100_000L)
        assertEquals("ev-1", checkingIn.receiveRiskCheck("ev-2", 101_000L, 101_000L).riskEventId)
        val alerted = AlertState().requestHelp(now = 100_000L)
        assertEquals(
            AlertStage.Alerted,
            alerted.receiveRiskCheck("ev-2", 101_000L, 101_000L).stage,
        )
    }

    @Test
    fun receiveRiskCheck_ignoresTheSameEventAgainAfterAnswering() {
        val answered =
            AlertState().receiveRiskCheck("ev-1", 100_000L, 100_000L).dismiss()
        assertEquals(AlertStage.None, answered.receiveRiskCheck("ev-1", 100_000L, 105_000L).stage)
        assertEquals(
            AlertStage.CheckIn,
            answered.receiveRiskCheck("ev-2", 105_000L, 105_000L).stage,
        )
    }

    @Test
    fun receiveRiskCheck_ignoresOldOrBlankChecks() {
        val tooOld = 100_000L + RISK_CHECK_MAX_AGE_MS + 1
        assertEquals(AlertStage.None, AlertState().receiveRiskCheck("ev-1", 100_000L, tooOld).stage)
        assertEquals(AlertStage.None, AlertState().receiveRiskCheck("", 100_000L, 100_000L).stage)
    }

    @Test
    fun isRiskCheckFresh_rules() {
        assertFalse(isRiskCheckFresh(requestedAt = 0L, now = 1_000L))
        assertTrue(isRiskCheckFresh(requestedAt = 100_000L, now = 100_000L + RISK_CHECK_MAX_AGE_MS))
        assertFalse(
            isRiskCheckFresh(requestedAt = 100_000L, now = 100_000L + RISK_CHECK_MAX_AGE_MS + 1),
        )
        // 폰 시계가 조금 빨라 질문 시각이 미래여도 띄운다.
        assertTrue(isRiskCheckFresh(requestedAt = 103_000L, now = 100_000L))
    }

    @Test
    fun riskAnswer_carriesTheEventOnlyForAPhoneCheck() {
        val fromPhone = AlertState().receiveRiskCheck("ev-1", 100_000L, 100_000L)
        assertEquals(RiskAnswer("ev-1", "SAFE", 110_000L), fromPhone.riskAnswer("SAFE", 110_000L))
        // 방패 길게 누르기(테스트)로 띄운 확인 질문은 폰에 답하지 않는다.
        assertNull(AlertState().startCheckIn(100_000L).riskAnswer("SAFE", 110_000L))
        // 답한 뒤(위험상황)에는 다시 답하지 않는다.
        assertNull(fromPhone.requestHelp(110_000L).riskAnswer("HELP", 111_000L))
    }

    @Test
    fun openSosConfirm_opensOnceFromNormalStage() {
        val open = AlertState().openSosConfirm(requestId = 1_000L)
        assertEquals(AlertStage.SosConfirm, open.stage)
        assertEquals(1_000L, open.sosRequestId)
        // 폰이 같은 확인 창을 다시 알려도(OPEN 메아리) 그대로다.
        assertEquals(open, open.openSosConfirm(1_000L))
        // 닫힌 뒤 같은 확인 창이 다시 와도 또 띄우지 않는다.
        assertEquals(AlertStage.None, open.closeSosConfirm(1_000L).openSosConfirm(1_000L).stage)
        // 확인 질문 중에는 SOS 확인을 띄우지 않는다.
        assertEquals(AlertStage.CheckIn, AlertState().startCheckIn(0L).openSosConfirm(2_000L).stage)
    }

    @Test
    fun closeSosConfirm_ignoresAnotherRequest() {
        val open = AlertState().openSosConfirm(1_000L)
        assertEquals(AlertStage.SosConfirm, open.closeSosConfirm(2_000L).stage)
        assertEquals(AlertStage.None, open.closeSosConfirm(1_000L).stage)
    }

    @Test
    fun sosResult_sentShowsDelivered() {
        val sending = AlertState().openSosConfirm(1_000L).sendSos(now = 5_000L)
        assertEquals(AlertStage.Alerted, sending.stage)
        assertEquals(SosDelivery.Sending, sending.delivery)
        val sent = sending.sosResult(1_000L, sent = true, now = 6_000L)
        assertEquals(SosDelivery.Delivered, sent.delivery)
        assertEquals(5_000L, sent.helpRequestedAt)
        // 폰에서 보낸 경우: 확인 화면에서 바로 전달됨으로 간다.
        val fromPhone = AlertState().openSosConfirm(1_000L).sosResult(1_000L, true, 7_000L)
        assertEquals(AlertStage.Alerted, fromPhone.stage)
        assertEquals(7_000L, fromPhone.helpRequestedAt)
    }

    @Test
    fun sosResult_failedReturnsToConfirmAndIgnoresOtherRequests() {
        val sending = AlertState().openSosConfirm(1_000L).sendSos(5_000L)
        val failed = sending.sosResult(1_000L, sent = false, now = 6_000L)
        assertEquals(AlertStage.SosConfirm, failed.stage)
        assertTrue(failed.sosFailed)
        assertFalse(failed.sendSos(7_000L).sosFailed)
        assertEquals(sending, sending.sosResult(2_000L, sent = true, now = 6_000L))
    }

    @Test
    fun isSosConfirmFresh_rejectsMissingOrOldValues() {
        assertTrue(isSosConfirmFresh(100_000L, 100_000L + SOS_CONFIRM_MAX_AGE_MS))
        assertFalse(isSosConfirmFresh(100_000L, 100_001L + SOS_CONFIRM_MAX_AGE_MS))
        assertFalse(isSosConfirmFresh(updatedAt = 0L, now = 100_000L))
    }

    @Test
    fun receiveRiskCheck_keepsTheCauseUntilTheQuestionCloses() {
        val voice = AlertState().receiveRiskCheck("ev-1", 100_000L, 100_000L, riskType = "scream")
        assertEquals(RiskCause.Voice, voice.riskCause)
        assertNull(voice.dismiss().riskCause)

        val impact = AlertState().receiveRiskCheck("ev-2", 100_000L, 100_000L, riskType = "fall")
        assertEquals(RiskCause.Impact, impact.riskCause)
    }

    @Test
    fun startCheckIn_hasNoCause() {
        val fromPhone = AlertState().receiveRiskCheck("ev-1", 100_000L, 100_000L, riskType = "fall")
        assertNull(fromPhone.dismiss().startCheckIn(200_000L).riskCause)
        assertNull(AlertState().startCheckIn(100_000L).riskCause)
    }

    @Test
    fun requestHelp_showsTheAlertScreenForItsTimeOnly() {
        val alerted = AlertState().requestHelp(100_000L)
        assertTrue(alerted.showsAlertScreen)
        assertEquals(ALERT_SCREEN_MS, alerted.alertScreenRemainingMs(100_000L))
        assertEquals(2_000L, alerted.alertScreenRemainingMs(100_000L + ALERT_SCREEN_MS - 2_000L))
        assertEquals(0L, alerted.alertScreenRemainingMs(100_000L + ALERT_SCREEN_MS + 1_000L))
    }

    @Test
    fun closeAlertScreen_returnsToGuidanceButKeepsTheAlert() {
        val closed = AlertState().requestHelp(100_000L).closeAlertScreen(100_000L)
        assertFalse(closed.showsAlertScreen)
        assertEquals(AlertStage.Alerted, closed.stage)
        // 화면을 닫아도 해제 신호가 오면 위험상황이 끝난다.
        assertEquals(AlertStage.None, closed.releasedBy(100_500L).stage)
    }

    @Test
    fun closeAlertScreen_ignoresAnotherAlert() {
        val alerted = AlertState().requestHelp(200_000L)
        assertTrue(alerted.closeAlertScreen(100_000L).showsAlertScreen)
        assertFalse(AlertState().closeAlertScreen(100_000L).showsAlertScreen)
    }

    @Test
    fun newAlert_showsTheScreenAgain() {
        val closed = AlertState().requestHelp(100_000L).closeAlertScreen(100_000L)
        val again = closed.dismiss().requestHelp(200_000L)
        assertTrue(again.showsAlertScreen)
    }
}
