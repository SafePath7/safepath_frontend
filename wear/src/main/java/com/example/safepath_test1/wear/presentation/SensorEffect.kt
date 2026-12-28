package com.example.safepath_test1.wear.presentation

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import com.example.safepath_test1.wear.sensors.WatchMotionSender
import com.example.safepath_test1.wear.sensors.WatchSensorManager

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
