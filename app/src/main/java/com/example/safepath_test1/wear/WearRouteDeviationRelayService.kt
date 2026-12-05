package com.example.safepath_test1.wear

import android.util.Log
import com.example.safepath_test1.wear.comm.DataLayerPaths
import com.example.safepath_test1.wear.comm.RouteDeviationAnswerKeys
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService

private const val TAG = "WearRouteDeviationRelay"

/**
 * 워치의 경로 이탈 답(ROUTE_DEVIATION_ANSWER)을 받아 WearRouteDeviation으로 SafePathMain에 넘긴다.
 * 폰 경로 이탈 화면의 답과 똑같이 처리되도록, 여기서는 서버를 부르지 않고 전달만 한다.
 */
class WearRouteDeviationRelayService : WearableListenerService() {

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        for (event in dataEvents) {
            if (event.type != DataEvent.TYPE_CHANGED) continue
            if (event.dataItem.uri.path != DataLayerPaths.ROUTE_DEVIATION_ANSWER) continue

            val dataMap = DataMapItem.fromDataItem(event.dataItem).dataMap
            val questionId = dataMap.getString(RouteDeviationAnswerKeys.QUESTION_ID) ?: continue
            val answer = dataMap.getString(RouteDeviationAnswerKeys.ANSWER) ?: continue
            Log.i(TAG, "Route deviation answer from watch questionId=$questionId answer=$answer")
            WearRouteDeviation.onWatchAnswer(questionId, answer)
        }
    }
}
