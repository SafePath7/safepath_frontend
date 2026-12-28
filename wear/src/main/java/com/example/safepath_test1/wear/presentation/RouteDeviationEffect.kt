package com.example.safepath_test1.wear.presentation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay

/** 경로 이탈 질문의 남은 시간을 줄이고, 마감이 지나면 화면만 닫는다. 시간 초과 답은 폰이 기존대로 보낸다. */
@Composable
internal fun RouteDeviationEffect(state: WearAppState) {
    val prompt = state.routeDeviation
    LaunchedEffect(prompt) {
        if (prompt == null) return@LaunchedEffect
        while (true) {
            val remaining = prompt.remainingMs(System.currentTimeMillis())
            state.showRouteDeviationRemaining(remaining)
            if (remaining <= 0L) {
                state.closeRouteDeviation()
                break
            }
            delay(200)
        }
    }
}
