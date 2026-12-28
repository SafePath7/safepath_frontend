package com.example.safepath_test1.wear.presentation

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import com.example.safepath_test1.wear.sensors.WatchMotionSender
import com.example.safepath_test1.wear.sensors.WatchSensorManager

// WearApp이 켜 두는 부작용(센서, 마이크, 통신, 타이머)을 화면 코드와 떼어 놓은 효과 함수들.
// 화면이 사라지면 각 효과가 스스로 정리된다.

/** 가속도·자이로를 20Hz로 모아 1초 묶음으로 폰의 WearDataRelayService에 전달한다(초당 한 번 전송). */
@Composable
internal fun SensorEffect(context: Context) {
    val sensorManager = remember { WatchSensorManager(context) }
    DisposableEffect(Unit) {
        sensorManager.startAccelCollection()
        sensorManager.startGyroCollection()
        onDispose { sensorManager.stopCollection() }
    }
    LaunchedEffect(sensorManager) {
        sensorManager.motionBatches.collect { batch -> WatchMotionSender.send(context, batch) }
    }
}
