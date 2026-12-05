package com.example.safepath_test1.wear.state

/**
 * 확인 질문 화면에 보여 줄 위험 원인. 폰이 RISK_CHECK로 보내는 riskType(AI의 risk_type)을 크게 두 갈래로 묶는다.
 * 값의 뜻은 AI 레포 docs/api/README.md의 "위험 유형 (risk_type)" 표를 따른다.
 */
internal enum class RiskCause {
    /** 마이크로 잡은 위험: 위험 문구(음성)와 비명·고함·파손음 같은 위험 소리. */
    Voice,

    /** 자이로·가속도로 잡은 위험: 낙상, 강한 충격, 격한 움직임. */
    Impact,
}

/** 음성·소리로 판정된 risk_type 값. */
private val VOICE_RISK_TYPES =
    setOf("danger_phrase", "scream", "shout", "glass_break", "impact", "loud_sound")

/** 움직임으로 판정된 risk_type 값. */
private val IMPACT_RISK_TYPES = setOf("fall", "motion_impact", "struggle")

/** [riskType]을 원인으로 바꾼다. 비었거나 모르는 값(UNKNOWN 등)이면 null이고, 화면은 일반 문구를 보여 준다. */
internal fun riskCauseOf(riskType: String?): RiskCause? =
    when (riskType?.trim()?.lowercase()) {
        in VOICE_RISK_TYPES -> RiskCause.Voice
        in IMPACT_RISK_TYPES -> RiskCause.Impact
        else -> null
    }
