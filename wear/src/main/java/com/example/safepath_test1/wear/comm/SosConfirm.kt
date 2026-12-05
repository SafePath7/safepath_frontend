package com.example.safepath_test1.wear.comm

import com.google.android.gms.wearable.DataMap

/**
 * 폰이 보낸 SOS 확인 창의 상태([DataLayerPaths.SOS_CONFIRM]).
 * [state]는 [SosConfirmStates]의 값이고, [requestId]로 지금 워치의 확인 화면과 같은 창인지 맞춘다.
 * [blocked]는 폰의 SOS 버튼이 막혀 있는지로, 워치 SOS 버튼도 같이 막는다.
 */
internal data class SosConfirm(
    val requestId: Long,
    val state: String,
    val updatedAt: Long,
    val blocked: Boolean,
)

/** SOS_CONFIRM DataMap을 읽는다. 값이 빠져 있으면 0과 빈 문자열이 되고, 그런 값은 AlertState가 무시한다. */
internal fun DataMap.toSosConfirm(): SosConfirm =
    SosConfirm(
        requestId = getLong(SosConfirmKeys.REQUEST_ID),
        state = getString(SosConfirmKeys.STATE, ""),
        updatedAt = getLong(SosConfirmKeys.UPDATED_AT),
        blocked = getBoolean(SosConfirmKeys.BLOCKED, false),
    )
