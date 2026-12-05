package com.example.safepath_test1.wear.comm

/*
 * 폰(app 모듈)과 워치(wear 모듈)가 Wearable Data Layer로 주고받는 경로와 DataMap 키의 유일한 원본.
 *
 * 두 모듈 모두 이 wear-contract 모듈을 가져다 쓴다. 경로나 키를 문자열로 직접 적지 말고 여기 상수를 쓴다.
 * 한 글자만 달라도 에러 없이 조용히 데이터가 안 오기 때문이다.
 * 값을 바꾸면 이미 설치된 상대편 앱과 통신이 끊기므로 폰과 워치를 함께 다시 설치하고, DataLayerContractTest도 같이 고친다.
 * 예외: AndroidManifest.xml의 pathPrefix는 상수를 쓸 수 없어 문자열로 적혀 있다(app·wear 둘 다). 경로를 바꾸면 그곳도 고친다.
 */

/** DataItem 경로. */
object DataLayerPaths {
    /** 폰 → 워치: 길안내 상태, 경로, 현재 위치, 회전 안내. */
    const val STATUS = "/safepath/status"

    /** 폰 → 워치: 지도 이미지와 그 투영 정보. */
    const val MAP = "/safepath/map"

    /** 폰 → 워치: 위험상황 해제 신호. DataMap의 "updatedAt"(밀리초)만 쓴다. */
    const val RELEASE = "/safepath/release"

    /** 폰 → 워치: 워치 앱 열기. AndroidManifest.xml의 WatchLaunchListenerService pathPrefix와 같은 값이어야 한다. */
    const val LAUNCH_WATCH = "/safepath/launch_watch"

    /** 워치 → 폰: 가속도·자이로. 20Hz 샘플을 1초씩 묶어 보낸다. */
    const val MOTION = "/safepath/motion"

    /** 워치 → 폰: 음성 조각. */
    const val VOICE = "/safepath/voice"

    /**
     * 워치 → 폰: 위험 확인 질문의 도움 요청·시간 초과로 워치가 위험상황 화면에 들어갔다는 신호.
     * 보호자 알림은 위험 이벤트 확정(CONFIRMED)으로 백엔드가 보내므로, 폰은 서버 SOS를 따로 보내지 않는다.
     * 워치의 SOS 버튼은 이 경로가 아니라 [SOS_REQUEST]로 폰의 SOS 확인 창을 연다.
     */
    const val SOS = "/safepath/sos"

    /** 폰 → 워치: SOS를 받았다는 답장. 워치는 이 답장이 와야 "전달됨"으로 보여 준다. */
    const val SOS_ACK = "/safepath/sos_ack"

    /**
     * 폰 → 워치: 위험 확인 질문("괜찮으신가요?"). 워치는 확인 질문 화면을 띄운다.
     * "/safepath/sos"로 시작하지 않게 지었다. 폰 매니페스트의 SOS pathPrefix에 걸리지 않게 하기 위해서다.
     */
    const val RISK_CHECK = "/safepath/risk_check"

    /** 워치 → 폰: 위험 확인 질문에 대한 답. */
    const val RISK_ANSWER = "/safepath/risk_answer"

    /**
     * 워치 → 폰: SOS 확인 요청(열기·전송·취소). 폰은 자기 SOS 확인 창과 같은 흐름으로 처리하고, 서버에는 폰만 보낸다.
     * 폰 매니페스트의 SOS pathPrefix("/safepath/sos")에 걸려 WearSosRelayService가 받는다.
     */
    const val SOS_REQUEST = "/safepath/sos_request"

    /**
     * 폰 → 워치: 폰 SOS 확인 창의 상태(열림·닫힘·발송됨·실패). 워치는 같은 확인 화면을 띄우거나 닫고 결과를 보여 준다.
     * [RISK_CHECK]처럼 "/safepath/sos"로 시작하지 않게 지었다. 폰의 SOS 서비스가 자기가 쓴 값으로 깨지 않게 하기 위해서다.
     */
    const val SOS_CONFIRM = "/safepath/confirm_sos"

    /**
     * 폰 → 워치: 경로 이탈 확인 질문(열림·닫힘). 폰의 "경로에서 벗어났어요" 화면과 같은 시점에 워치에도 띄운다(명세 W-03).
     * 질문 수신·답 전송·재탐색·시간 초과는 폰이 기존대로 하고, 워치는 같은 질문을 보여 주고 답만 넘긴다.
     */
    const val ROUTE_DEVIATION_CHECK = "/safepath/route_deviation_check"

    /** 워치 → 폰: 경로 이탈 확인 질문에 대한 답(경로 다시 찾기·원래 경로). */
    const val ROUTE_DEVIATION_ANSWER = "/safepath/route_deviation_answer"
}

/** [DataLayerPaths.STATUS] DataMap 키와 값. */
object StatusKeys {
    const val UPDATED_AT = "updatedAt"
    const val STATE = "state"
    const val ROUTE_TYPE = "routeType"
    const val DISTANCE_METERS = "distanceMeters"
    const val DESTINATION_NAME = "destinationName"
    const val ROUTE_POINTS = "routePoints"
    const val ROUTE_STEPS = "routeSteps"
    const val DEST_LAT = "destLat"
    const val DEST_LNG = "destLng"
    const val CUR_LAT = "curLat"
    const val CUR_LNG = "curLng"
}

/** [StatusKeys.STATE]가 가질 수 있는 값. */
object StatusStates {
    /** 길안내 없음. 워치는 모르는 값도 대기로 보지만, 폰은 이 값을 보낸다. */
    const val IDLE = "IDLE"
    const val SEARCHING = "SEARCHING"
    const val FOUND = "FOUND"
}

/** [DataLayerPaths.MAP] DataMap 키. */
object MapKeys {
    const val IMAGE = "image"
    const val CENTER_LAT = "centerLat"
    const val CENTER_LNG = "centerLng"
    const val ZOOM = "zoom"
    const val IMAGE_PX = "imagePx"
    const val UPDATED_AT = "updatedAt"
}

/** [DataLayerPaths.RELEASE] DataMap 키. */
object ReleaseKeys {
    const val UPDATED_AT = "updatedAt"
}

/** [DataLayerPaths.LAUNCH_WATCH] DataMap 키. 같은 요청이 중복으로 걸러지지 않도록 매번 요청 시각을 담는다. */
object LaunchKeys {
    const val REQUESTED_AT = "requestedAt"
}

/**
 * [DataLayerPaths.MOTION] DataMap 키. 워치는 20Hz 샘플을 1초씩 모아 배열로 보낸다.
 * 모든 배열의 길이가 같고, 같은 위치(i번째)의 값들이 샘플 하나다.
 */
object MotionKeys {
    /** 측정 속도(Hz, Int). */
    const val RATE_HZ = "rateHz"

    /** 샘플별 측정 시각(LongArray, Unix epoch 밀리초). AI 서버의 `captured_at`과 같은 기준이다. */
    const val TIMESTAMPS = "timestamps"

    /** 샘플별 가속도(FloatArray, m/s²). */
    const val ACCEL_X = "accelX"
    const val ACCEL_Y = "accelY"
    const val ACCEL_Z = "accelZ"

    /** 샘플별 각속도(FloatArray, rad/s). */
    const val GYRO_X = "gyroX"
    const val GYRO_Y = "gyroY"
    const val GYRO_Z = "gyroZ"
}

/** [DataLayerPaths.VOICE] DataMap 키와 값. */
object VoiceKeys {
    const val FORMAT = "format"
    const val AUDIO = "audio"
    const val SEQ = "seq"
    const val CAPTURED_AT = "capturedAt"

    /** [FORMAT] 값: AAC-LC(ADTS)로 압축한 조각. */
    const val FORMAT_AAC = "aac"

    /** [FORMAT] 값: 압축하지 못했을 때 보내는 16비트 PCM 원본. */
    const val FORMAT_PCM16 = "pcm16"
}

/** [DataLayerPaths.SOS] DataMap 키. */
object SosKeys {
    const val TRIGGERED_AT = "triggeredAt"
}

/** [DataLayerPaths.SOS_REQUEST] DataMap 키. */
object SosRequestKeys {
    /** 확인 창을 구분하는 값(Long, 확인 창을 연 기기의 시각 ms). 전송·취소는 열 때 받은 값을 그대로 담는다. */
    const val REQUEST_ID = "requestId"

    /** 요청([SosRequestActions]의 값 중 하나, String). */
    const val ACTION = "action"

    /** 워치가 요청한 시각(Long, Unix epoch 밀리초). 같은 요청을 다시 보내도 걸러지지 않게 매번 담는다. */
    const val REQUESTED_AT = "requestedAt"
}

/** [SosRequestKeys.ACTION]이 가질 수 있는 값. */
object SosRequestActions {
    /** 워치의 SOS 버튼을 눌렀다. 폰은 SOS 확인 창을 연다. */
    const val OPEN = "OPEN"

    /** 워치에서 "SOS 전송"을 눌렀다. 폰이 서버로 보낸다. */
    const val SEND = "SEND"

    /** 워치에서 "취소"를 눌렀다. 폰은 확인 창을 닫는다. */
    const val CANCEL = "CANCEL"
}

/** [DataLayerPaths.SOS_CONFIRM] DataMap 키. */
object SosConfirmKeys {
    /** 확인 창을 구분하는 값(Long). 워치가 열었으면 워치가 보낸 [SosRequestKeys.REQUEST_ID]를 그대로 돌려준다. */
    const val REQUEST_ID = "requestId"

    /** 상태([SosConfirmStates]의 값 중 하나, String). */
    const val STATE = "state"

    /** 폰이 상태를 보낸 시각(Long, Unix epoch 밀리초). 같은 상태를 다시 보내도 걸러지지 않게 매번 담는다. */
    const val UPDATED_AT = "updatedAt"

    /**
     * 폰의 SOS 버튼이 막혀 있는지(Boolean). 이번 귀가에서 위험이 확정되면 폰이 SOS를 막고, 워치도 SOS 버튼을 막는다.
     * 경로 하나에 마지막 값만 남으므로 결과(STATE)와 섞이지 않게 매번 함께 담는다.
     */
    const val BLOCKED = "blocked"
}

/** [SosConfirmKeys.STATE]가 가질 수 있는 값. */
object SosConfirmStates {
    /** 폰에 SOS 확인 창이 열렸다. */
    const val OPEN = "OPEN"

    /** 보내지 않고 닫혔다(취소). */
    const val CLOSED = "CLOSED"

    /** 서버 발송에 성공했다. */
    const val SENT = "SENT"

    /** 서버 발송에 실패했다. */
    const val FAILED = "FAILED"

    /** 확인 창 변화 없이 [SosConfirmKeys.BLOCKED](SOS 버튼을 막을지)만 알린다. */
    const val SYNC = "SYNC"
}

/** [DataLayerPaths.ROUTE_DEVIATION_CHECK] DataMap 키. */
object RouteDeviationCheckKeys {
    /** 경로 이탈 질문 ID(String). 백엔드가 준 값을 그대로 담고, 워치는 답할 때 그대로 돌려준다. */
    const val QUESTION_ID = "questionId"

    /** 상태([RouteDeviationStates]의 값 중 하나, String). */
    const val STATE = "state"

    /** 응답 마감 시각(Long, Unix epoch 밀리초). 폰과 워치가 같은 남은 초를 보여 주는 기준이다. */
    const val DEADLINE_AT = "deadlineAt"

    /** 폰이 보낸 시각(Long, Unix epoch 밀리초). 같은 내용을 다시 보내도 걸러지지 않게 매번 담는다. */
    const val UPDATED_AT = "updatedAt"
}

/** [RouteDeviationCheckKeys.STATE]가 가질 수 있는 값. */
object RouteDeviationStates {
    /** 폰에 경로 이탈 질문이 떠 있다. */
    const val OPEN = "OPEN"

    /** 질문이 닫혔다(어느 쪽이든 답했거나 시간이 지남). */
    const val CLOSED = "CLOSED"
}

/** [DataLayerPaths.ROUTE_DEVIATION_ANSWER] DataMap 키. */
object RouteDeviationAnswerKeys {
    /** 답한 질문의 [RouteDeviationCheckKeys.QUESTION_ID]를 그대로 돌려준다. */
    const val QUESTION_ID = "questionId"

    /** 답([RouteDeviationAnswers]의 값 중 하나, String). */
    const val ANSWER = "answer"

    /** 워치에서 답한 시각(Long, Unix epoch 밀리초). */
    const val ANSWERED_AT = "answeredAt"
}

/** [RouteDeviationAnswerKeys.ANSWER]가 가질 수 있는 값. 폰은 그대로 백엔드 답(answerDeviation)으로 쓴다. */
object RouteDeviationAnswers {
    /** "경로 다시 찾기". */
    const val REROUTE = "YES"

    /** "원래 경로로 갈게요". */
    const val KEEP = "NO"
}

/** [DataLayerPaths.SOS_ACK] DataMap 키. */
object SosAckKeys {
    /** 받은 SOS의 [SosKeys.TRIGGERED_AT]을 그대로 돌려준다. 워치는 지금 위험상황의 요청 시각과 같을 때만 전달됨으로 본다. */
    const val TRIGGERED_AT = "triggeredAt"
}

/** [DataLayerPaths.RISK_CHECK] DataMap 키. */
object RiskCheckKeys {
    /** 위험 이벤트 ID(String). 숫자 ID여도 문자열로 담는다. 워치는 답할 때 그대로 돌려준다. */
    const val EVENT_ID = "eventId"

    /**
     * 위험 종류(String). AI의 risk_type 값을 그대로 담는다(AI 레포 docs/api/README.md "위험 유형" 표).
     * 워치는 음성·소리(danger_phrase 등)와 움직임(fall 등) 두 갈래로 묶어 확인 질문에 원인을 보여 준다.
     */
    const val RISK_TYPE = "riskType"

    /** 폰이 질문을 보낸 시각(Long, Unix epoch 밀리초). 같은 질문을 다시 보내도 걸러지지 않게 매번 담는다. */
    const val REQUESTED_AT = "requestedAt"
}

/** [DataLayerPaths.RISK_ANSWER] DataMap 키. */
object RiskAnswerKeys {
    /** 답한 질문의 [RiskCheckKeys.EVENT_ID]를 그대로 돌려준다. */
    const val EVENT_ID = "eventId"

    /** 답([RiskAnswers]의 값 중 하나, String). */
    const val ANSWER = "answer"

    /** 워치에서 답이 정해진 시각(Long, Unix epoch 밀리초). */
    const val ANSWERED_AT = "answeredAt"
}

/** [RiskAnswerKeys.ANSWER]가 가질 수 있는 값. */
object RiskAnswers {
    /** "괜찮아요"를 눌렀다. */
    const val SAFE = "SAFE"

    /** "도움 요청"을 눌렀다. */
    const val HELP = "HELP"

    /** 제한 시간 안에 아무것도 누르지 않았다. */
    const val NO_RESPONSE = "NO_RESPONSE"
}
