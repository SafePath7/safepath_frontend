package com.example.safepath_test1.wear.presentation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import com.example.safepath_test1.wear.state.AlertStage
import com.example.safepath_test1.wear.state.SOS_ACK_TIMEOUT_MS
import kotlinx.coroutines.delay

/**
 * 위험 감지 흐름의 시간에 따른 동작.
 * 폰의 해제 신호가 오면 위험상황 화면을 닫고, 확인 질문은 남은 시간을 줄이다가 0이 되면 [onCheckInTimeout]을 부른다.
 * 위험상황이 되면 [SOS_ACK_TIMEOUT_MS] 뒤에 폰의 답장이 왔는지 확인해서, 없으면 아직 전달되지 않았다고 보여 준다.
 */
@Composable
internal fun AlertEffects(state: WearAppState, onCheckInTimeout: () -> Unit) {
    val currentOnCheckInTimeout by rememberUpdatedState(onCheckInTimeout)

    // 폰에서 해제 신호가 오면 위험상황 화면을 닫고 평소 화면(길안내)으로 돌아간다.
    LaunchedEffect(state.releaseSignalAt) { state.releaseIfSignalled() }

    LaunchedEffect(state.alert.stage, state.alert.helpRequestedAt) {
        if (state.alert.stage != AlertStage.Alerted) return@LaunchedEffect
        val waitMs = state.alert.helpRequestedAt + SOS_ACK_TIMEOUT_MS - System.currentTimeMillis()
        delay(waitMs.coerceAtLeast(0L))
        state.checkSosAckOverdue()
    }

    // 위험상황 화면은 ALERT_SCREEN_MS 동안만 보여 주고 길안내 화면으로 돌아간다(위험상황은 해제될 때까지 이어진다).
    LaunchedEffect(state.alert.stage, state.alert.helpRequestedAt) {
        if (!state.alert.showsAlertScreen) return@LaunchedEffect
        val requestedAt = state.alert.helpRequestedAt
        delay(state.alert.alertScreenRemainingMs(System.currentTimeMillis()))
        state.closeAlertScreen(requestedAt)
    }

    LaunchedEffect(state.alert.stage, state.alert.checkInStartedAt) {
        if (state.alert.stage != AlertStage.CheckIn) return@LaunchedEffect
        while (true) {
            val remaining = state.alert.checkInRemainingMs(System.currentTimeMillis())
            if (remaining <= 0) {
                currentOnCheckInTimeout()
                break
            }
            state.showCheckInRemaining(remaining)
            delay(100)
        }
    }
}
