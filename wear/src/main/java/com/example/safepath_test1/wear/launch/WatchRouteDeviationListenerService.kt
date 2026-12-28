package com.example.safepath_test1.wear.launch

import android.app.NotificationManager
import android.util.Log
import com.example.safepath_test1.wear.comm.DataLayerPaths
import com.example.safepath_test1.wear.comm.RouteDeviationStates
import com.example.safepath_test1.wear.comm.toRouteDeviationCheck
import com.example.safepath_test1.wear.state.isRouteDeviationOpen
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService

private const val TAG = "WatchRouteDeviationListener"

/**
 * 폰에 경로 이탈 확인 질문이 떴을 때(ROUTE_DEVIATION_CHECK의 OPEN) 워치 앱이 화면에 없으면 앱을 연다.
 * 질문을 띄우는 것은 앱 화면의 WatchDataReceiver가 한다. WatchRiskCheckListenerService와 같이 앱이 꺼져 있거나
 * 뒤로 가 있어서 질문을 놓치는 경우만 메운다. 앱이 보이거나 마감이 지난 질문이면 아무것도 하지 않는다.
 */
class WatchRouteDeviationListenerService : WearableListenerService() {

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        dataEvents.forEachChanged(DataLayerPaths.ROUTE_DEVIATION_CHECK) { item ->
            val check = DataMapItem.fromDataItem(item).dataMap.toRouteDeviationCheck()
            if (check.state != RouteDeviationStates.OPEN) return@forEachChanged
            val visible = WatchAppVisibility.isVisible
            val open = isRouteDeviationOpen(check.deadlineAt, System.currentTimeMillis())
            Log.i(
                TAG,
                "Route deviation check received questionId=${check.questionId} " +
                    "visible=$visible open=$open",
            )
            if (visible || !open) return@forEachChanged

            WatchAppOpener.bringToFront(this, ROUTE_DEVIATION_NOTICE)
        }
    }
}

private val ROUTE_DEVIATION_NOTICE =
    OpenAppNotice(
        channelId = "safepath_route_deviation",
        channelName = "SafePath 경로 이탈 확인",
        importance = NotificationManager.IMPORTANCE_HIGH,
        notificationId = 1004,
        title = "경로를 벗어났어요",
        text = "탭하여 응답하기",
    )
