package com.example.safepath_test1.wear.presentation

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import com.example.safepath_test1.wear.sensors.WatchVoiceRecorder
import com.example.safepath_test1.wear.sensors.WatchVoiceSender

/**
 * 길안내 중([active])에만 마이크로 녹음해서 1초 조각을 폰으로 보낸다.
 * 길안내가 끝나면(상태가 Found가 아니게 되면) 바로 멈춰서, 안내가 끝난 뒤에도 계속 듣거나 배터리를 쓰지 않는다.
 */
@Composable
internal fun VoiceCaptureEffect(context: Context, active: Boolean) {
    val voiceRecorder = remember { WatchVoiceRecorder(context) }
    LaunchedEffect(active) {
        if (active) {
            WatchVoiceSender.startSession()
            voiceRecorder.start()
        } else {
            voiceRecorder.stop()
            WatchVoiceSender.stopSession()
        }
    }
    LaunchedEffect(voiceRecorder) {
        voiceRecorder.audioChunks.collect { chunk -> WatchVoiceSender.send(context, chunk) }
    }
    DisposableEffect(Unit) {
        onDispose {
            voiceRecorder.stop()
            WatchVoiceSender.stopSession()
        }
    }
}
