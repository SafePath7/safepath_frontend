package com.example.safepath_test1.wear

import com.google.gson.Gson
import com.google.gson.annotations.SerializedName

/** AI 분석 요청(/api/ai/analyze)의 motion 필드에 넣는 측정 속도(Hz). 워치와 폰 센서 모두 20Hz다. */
internal const val AI_MOTION_RATE_HZ = 20

/** [aiMotionJson]의 source 값: 워치 센서. */
internal const val AI_MOTION_SOURCE_WATCH = "watch"

/** [aiMotionJson]의 source 값: 워치가 연결되지 않아 폰 센서로 잰 값. */
internal const val AI_MOTION_SOURCE_PHONE = "phone"

/** AI 담당과 정한 motion 필드 형식. samples의 한 줄은 [t_ms, ax, ay, az, gx, gy, gz]다. */
private data class AiMotion(
    @SerializedName("rate_hz") val rateHz: Int,
    @SerializedName("source") val source: String,
    @SerializedName("samples") val samples: List<List<Number>>,
)

/**
 * 움직임 샘플을 AI 분석 요청의 motion 필드 JSON으로 만든다.
 *
 * [samples]는 recentMotion.window(capturedAt)처럼 음성 3초와 같은 구간을 시각 순으로 넘긴다.
 * t_ms는 센서가 측정한 실제 시각(Unix epoch 밀리초), 가속도는 중력을 포함한 m/s², 자이로는 rad/s 그대로 보낸다.
 * 예: {"rate_hz":20,"source":"watch","samples":[[1795271885449,0.1,9.8,0.2,0.0,0.01,0.0]]}
 */
internal fun aiMotionJson(samples: List<MotionSample>, source: String): String =
    Gson().toJson(
        AiMotion(
            rateHz = AI_MOTION_RATE_HZ,
            source = source,
            samples = samples.map { listOf(it.tMs, it.ax, it.ay, it.az, it.gx, it.gy, it.gz) },
        ),
    )
