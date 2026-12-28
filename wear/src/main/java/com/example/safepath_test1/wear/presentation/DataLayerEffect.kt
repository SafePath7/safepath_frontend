package com.example.safepath_test1.wear.presentation

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import com.example.safepath_test1.wear.comm.WatchDataReceiver
import kotlinx.coroutines.delay

private const val TAG = "WearEffects"

/**
 * 폰이 보내는 값(상태, 지도 이미지, 해제 신호, SOS 답장, 위험 확인 질문, SOS 확인 창, 경로 이탈 질문)을 받아
 * [state]에 반영한다.
 * 받는 방법과 순서 규칙은 WatchDataReceiver에 있다.
 */
@Composable
internal fun DataLayerEffect(context: Context, state: WearAppState) {
    val scope = rememberCoroutineScope()
    DisposableEffect(Unit) {
        val receiver =
            WatchDataReceiver(
                context = context,
                scope = scope,
                onStatus = { update ->
                    state.onStatus(update)
                    Log.i(TAG, "New status=${state.status}")
                },
                onMapImage = state::onMapImage,
                onRelease = state::onRelease,
                onSosAck = state::onSosAck,
                onRouteDeviationCheck = { check ->
                    state.onRouteDeviationCheck(check)
                    Log.i(
                        TAG,
                        "Route deviation questionId=${check.questionId} state=${check.state} " +
                            "shown=${state.routeDeviation?.questionId == check.questionId}",
                    )
                },
                onSosConfirm = { confirm ->
                    state.onSosConfirm(confirm)
                    Log.i(
                        TAG,
                        "SOS confirm requestId=${confirm.requestId} state=${confirm.state} " +
                            "stage=${state.alert.stage}",
                    )
                },
                onRiskCheck = { check ->
                    val shown = state.onRiskCheck(check)
                    Log.i(
                        TAG,
                        "Risk check eventId=${check.eventId} riskType=${check.riskType} " +
                            "requestedAt=${check.requestedAt} shown=$shown",
                    )
                },
            )
        receiver.start()
        onDispose { receiver.stop() }
    }
}

/** 폰에서 오래 아무 값도 안 오면 30초마다 확인해서 연결 끊김으로 바꾼다. */
@Composable
internal fun StaleStatusEffect(state: WearAppState) {
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            state.markStaleIfNeeded()
        }
    }
}
