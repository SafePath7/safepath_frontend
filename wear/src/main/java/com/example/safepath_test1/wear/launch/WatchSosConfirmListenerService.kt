package com.example.safepath_test1.wear.launch

import android.app.NotificationManager
import android.content.Intent
import android.util.Log
import com.example.safepath_test1.wear.comm.DataLayerPaths
import com.example.safepath_test1.wear.comm.SosConfirmStates
import com.example.safepath_test1.wear.comm.toSosConfirm
import com.example.safepath_test1.wear.state.isSosConfirmFresh
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService

private const val TAG = "WatchSosConfirmListener"

/**
 * 폰에서 SOS 확인 창이 열렸을 때(SOS_CONFIRM의 OPEN) 워치 앱이 화면에 없으면 앱을 연다.
 *
 * 확인 화면을 띄우는 것은 앱 화면의 WatchDataReceiver가 한다. 이 서비스는 WatchRiskCheckListenerService와 같이
 * 앱이 꺼져 있거나 뒤로 가 있어서 확인 창을 놓치는 경우만 메운다. 앱이 보이거나 오래된 값이면 아무것도 하지 않는다.
 */
class WatchSosConfirmListenerService : WearableListenerService() {

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        for (event in dataEvents) {
            if (event.type != DataEvent.TYPE_CHANGED) continue
            if (event.dataItem.uri.path != DataLayerPaths.SOS_CONFIRM) continue

            val confirm = DataMapItem.fromDataItem(event.dataItem).dataMap.toSosConfirm()
            if (confirm.state != SosConfirmStates.OPEN) continue
            val visible = WatchAppVisibility.isVisible
            val fresh = isSosConfirmFresh(confirm.updatedAt, System.currentTimeMillis())
            Log.i(
                TAG,
                "SOS confirm received requestId=${confirm.requestId} visible=$visible fresh=$fresh",
            )
            if (visible || !fresh) continue

            WatchAppOpener.open(
                context = this,
                intentFlags =
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                notice = SOS_CONFIRM_NOTICE,
            )
        }
    }
}

private val SOS_CONFIRM_NOTICE =
    OpenAppNotice(
        channelId = "safepath_sos_confirm",
        channelName = "SafePath SOS 확인",
        importance = NotificationManager.IMPORTANCE_HIGH,
        notificationId = 1003,
        title = "보호자에게 SOS를 보낼까요?",
        text = "탭하여 응답하기",
    )
