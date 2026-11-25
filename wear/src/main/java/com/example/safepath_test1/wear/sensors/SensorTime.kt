package com.example.safepath_test1.wear.sensors

import android.os.SystemClock

/**
 * 센서 이벤트의 측정 시각([eventNanos], SensorEvent.timestamp)을 Unix epoch 밀리초로 바꾼다.
 *
 * SensorEvent.timestamp는 부팅 후 경과 시간(elapsedRealtimeNanos 기준)이라 실제 시각이 아니다.
 * "지금 실제 시각 - (지금 경과 시간 - 측정 경과 시간)"으로 측정한 순간의 실제 시각을 구한다.
 * 받은 시각(System.currentTimeMillis())을 쓰면 워치가 잠깐 멈췄다가 센서 값을 몰아 받을 때
 * 여러 샘플이 같은 시각이 되어, 폰 버퍼에서 겹쳐 버려졌다. 시각 형식은 AI 담당과 epoch 밀리초로 정했다.
 */
internal fun sensorEventEpochMs(
    eventNanos: Long,
    nowMs: Long = System.currentTimeMillis(),
    nowElapsedNanos: Long = SystemClock.elapsedRealtimeNanos(),
): Long = nowMs - (nowElapsedNanos - eventNanos) / 1_000_000
