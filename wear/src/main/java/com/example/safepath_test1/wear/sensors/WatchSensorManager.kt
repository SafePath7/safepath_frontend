package com.example.safepath_test1.wear.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.util.Log
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

private const val TAG = "WatchSensorManager"

/**
 * 센서에 요청하는 읽기 간격(10ms, 100Hz). 남기는 샘플은 [MOTION_RATE_HZ](20Hz, 50ms 박자)다.
 *
 * 50ms로 요청했더니 실기기(Galaxy Watch 5)는 약 40ms마다 값을 줘서, 50ms 박자마다 "그 뒤 첫 값"을 고르면
 * 측정 시각 간격이 40·40·40·80ms로 들쭉날쭉했다(10초 녹화에서 40ms 154번, 80ms 43번).
 * 10ms마다 읽으면 고른 값이 박자에서 10ms 안이라 간격이 50ms ± 10ms로 고르다.
 */
private const val SAMPLING_PERIOD_US = 10_000

/**
 * 워치에 내장된 가속도계와 자이로스코프를 읽는다.
 *
 * 사용법(WearEffects.kt의 SensorEffect 참고): DisposableEffect에서 두 센서 수집을 시작하고 onDispose에서
 * stopCollection()을 불러 화면이 사라지면 멈추게 한 뒤, [motionBatches]를 collect해서 1초 묶음을 전달한다.
 *
 * 샘플은 센서 콜백 안에서 바로 [MotionBatcher]에 넣어 묶는다. 최신 값 하나만 들고 있는 StateFlow로 넘기면
 * 받는 쪽이 늦을 때 중간 샘플이 덮어써져 빠지기 때문이다.
 *
 * 센서는 100Hz(SAMPLING_PERIOD_US)로 읽고, MotionSampleAccumulator가 그중 20Hz 박자의 값만 남긴다.
 * 이 속도에는 실행 중 권한이 필요 없다. HIGH_SAMPLING_RATE_SENSORS는 Android 12+에서 200Hz를 넘을 때만 필요하다.
 */
internal class WatchSensorManager(context: Context) {

    private val sensorManager =
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accelerometer: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyroscope: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    private val accumulator = MotionSampleAccumulator()

    private val batcher = MotionBatcher()

    private val _motionBatches = MutableSharedFlow<MotionBatch>(extraBufferCapacity = 8)

    /** 두 센서를 합친 20Hz 샘플의 1초 묶음. 두 센서가 모두 값을 보내기 시작해야 나온다. */
    val motionBatches: SharedFlow<MotionBatch> = _motionBatches.asSharedFlow()

    private val listener =
        object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val updated =
                    when (event.sensor.type) {
                        Sensor.TYPE_ACCELEROMETER ->
                            accumulator.updateAcceleration(
                                event.values[0],
                                event.values[1],
                                event.values[2],
                                event.timestamp,
                                sensorEventEpochMs(event.timestamp),
                            )
                        Sensor.TYPE_GYROSCOPE ->
                            accumulator.updateRotation(
                                event.values[0],
                                event.values[1],
                                event.values[2],
                                event.timestamp,
                                sensorEventEpochMs(event.timestamp),
                            )
                        else -> return
                    } ?: return
                batcher.add(updated)?.let { batch ->
                    if (!_motionBatches.tryEmit(batch)) Log.w(TAG, "Dropped a motion batch")
                }
                // 20Hz라 로그 문자열을 매번 만들면 낭비다. 필요할 때만
                // `adb shell setprop log.tag.WatchSensorManager DEBUG`로 켠다.
                if (Log.isLoggable(TAG, Log.DEBUG)) {
                    Log.d(
                        TAG,
                        "accel=(%.2f, %.2f, %.2f) gyro=(%.2f, %.2f, %.2f)"
                            .format(
                                updated.accelX,
                                updated.accelY,
                                updated.accelZ,
                                updated.gyroX,
                                updated.gyroY,
                                updated.gyroZ,
                            ),
                    )
                }
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}
        }

    /** 가속도계 수집을 시작한다. startGyroCollection()도 함께 불러도 안전하다. */
    fun startAccelCollection() {
        accelerometer?.let { sensorManager.registerListener(listener, it, SAMPLING_PERIOD_US) }
    }

    /** 자이로스코프 수집을 시작한다. startAccelCollection()도 함께 불러도 안전하다. */
    fun startGyroCollection() {
        gyroscope?.let { sensorManager.registerListener(listener, it, SAMPLING_PERIOD_US) }
    }

    /** 두 센서를 모두 멈춘다. 센서가 배터리를 계속 쓰지 않도록 onDispose에서 부른다. */
    fun stopCollection() {
        sensorManager.unregisterListener(listener)
        accumulator.reset()
        batcher.reset()
    }
}
