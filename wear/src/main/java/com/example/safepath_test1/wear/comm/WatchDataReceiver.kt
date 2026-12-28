package com.example.safepath_test1.wear.comm

import android.content.Context
import android.util.Log
import com.example.safepath_test1.wear.state.isRouteDeviationOpen
import com.example.safepath_test1.wear.state.isSosConfirmFresh
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private const val TAG = "WatchDataReceiver"

/**
 * 폰이 Data Layer로 보낸 값(길안내 상태, 지도 이미지, 위험상황 해제 신호, SOS 답장, 위험 확인 질문, SOS 확인 창,
 * 경로 이탈 질문)을 받아 콜백으로 넘긴다.
 *
 * 콜백은 DataClient가 부르는 스레드(메인)에서 불린다. 지도 이미지는 [scope]에서 내려받아 디코딩한 뒤
 * 그 스코프의 스레드로 돌아와 [onMapImage]를 부른다. 화면이 사라질 때 [stop]을 부른다.
 *
 * - 리스너를 먼저 등록하고 이미 있는 값을 읽는다. 그래야 읽는 도중에 온 새 값을 놓치지 않는다.
 * - 이미 있는 값을 읽은 결과는, 그 종류의 새 값이 리스너로 이미 온 뒤라면 버린다(옛 값이 새 값을 덮지 않게).
 * - 지도 이미지는 가장 최근 요청의 결과만 쓴다. 이미지 두 장이 연달아 와도 늦게 끝난 옛 이미지가 새 이미지를 덮지 않는다.
 * - 해제 신호와 SOS 답장은 리스너로 온 것만 쓴다. 앱을 켤 때 남아 있던 옛 값은 무시한다.
 * - 위험 확인 질문은 이미 있는 값도 넘긴다. 앱이 꺼져 있을 때 온 질문은 WatchRiskCheckListenerService가 앱을 열고,
 *   그 질문은 리스너 등록 전에 와 있어서 이미 있는 값으로만 읽히기 때문이다. 단, 워치가 이미 답한 질문
 *   (워치가 쓴 RISK_ANSWER의 eventId가 같음)은 넘기지 않는다. 오래된 질문을 거르는 것은 AlertState가 한다.
 * - SOS 확인 창은 리스너로 온 것을 쓰고, 이미 있는 값은 아직 열려 있는 최근 창(OPEN)일 때만 넘긴다.
 *   그 밖의 이미 있는 값은 SOS 버튼을 막을지만 쓰도록 SYNC로 바꿔 넘긴다.
 *   앱이 꺼져 있을 때 폰이 연 창은 WatchSosConfirmListenerService가 앱을 열고, 여기서 이미 있는 값으로 읽힌다.
 * - 경로 이탈 질문은 리스너로 온 것을 쓰고, 이미 있는 값은 마감 전의 열린 질문이면서 워치가 아직 답하지 않은
 *   질문(워치가 쓴 ROUTE_DEVIATION_ANSWER의 questionId가 다름)일 때만 넘긴다.
 *   앱이 꺼져 있을 때 온 질문은 WatchRouteDeviationListenerService가 앱을 열고, 여기서 이미 있는 값으로 읽힌다.
 */
internal class WatchDataReceiver(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onStatus: (StatusUpdate) -> Unit,
    private val onMapImage: (MapImage) -> Unit,
    private val onRelease: (updatedAt: Long) -> Unit,
    private val onSosAck: (triggeredAt: Long) -> Unit,
    private val onRiskCheck: (RiskCheck) -> Unit,
    private val onSosConfirm: (SosConfirm) -> Unit,
    private val onRouteDeviationCheck: (RouteDeviationCheck) -> Unit,
) {
    private val dataClient = Wearable.getDataClient(context)

    private var statusSeenFromListener = false
    private var mapSeenFromListener = false
    private var mapRequestId = 0

    private val listener =
        DataClient.OnDataChangedListener { dataEvents ->
            for (event in dataEvents) {
                Log.i(TAG, "DataEvent type=${event.type} path=${event.dataItem.uri.path}")
                if (event.type == DataEvent.TYPE_CHANGED) {
                    handle(event.dataItem, fromListener = true)
                }
            }
            dataEvents.release()
        }

    fun start() {
        dataClient.addListener(listener)
        Log.i(TAG, "Registered DataClient listener")

        // 리스너는 앞으로 바뀌는 값만 알려 주므로, 이미 있는 값은 따로 읽는다.
        dataClient.dataItems
            .addOnSuccessListener { dataItems ->
                // 질문과 워치의 답은 순서 없이 읽히므로 둘 다 모은 뒤에 판단한다.
                var existingRiskCheck: RiskCheck? = null
                var answeredEventId: String? = null
                var existingDeviation: RouteDeviationCheck? = null
                var answeredQuestionId: String? = null
                for (i in 0 until dataItems.count) {
                    val item = dataItems[i]
                    when (item.uri.path) {
                        DataLayerPaths.RISK_CHECK ->
                            existingRiskCheck = DataMapItem.fromDataItem(item).dataMap.toRiskCheck()
                        DataLayerPaths.RISK_ANSWER -> {
                            val dataMap = DataMapItem.fromDataItem(item).dataMap
                            answeredEventId = dataMap.getString(RiskAnswerKeys.EVENT_ID)
                        }
                        DataLayerPaths.ROUTE_DEVIATION_CHECK ->
                            existingDeviation =
                                DataMapItem.fromDataItem(item).dataMap.toRouteDeviationCheck()
                        DataLayerPaths.ROUTE_DEVIATION_ANSWER -> {
                            val dataMap = DataMapItem.fromDataItem(item).dataMap
                            answeredQuestionId =
                                dataMap.getString(RouteDeviationAnswerKeys.QUESTION_ID)
                        }
                        else -> handle(item, fromListener = false)
                    }
                }
                dataItems.release()
                existingRiskCheck
                    ?.takeIf { it.eventId != answeredEventId }
                    ?.let(onRiskCheck)
                existingDeviation
                    ?.takeIf {
                        it.state == RouteDeviationStates.OPEN &&
                            it.questionId != answeredQuestionId &&
                            isRouteDeviationOpen(it.deadlineAt, System.currentTimeMillis())
                    }
                    ?.let(onRouteDeviationCheck)
            }
            .addOnFailureListener { e -> Log.e(TAG, "Failed to read existing DataItems", e) }
    }

    fun stop() {
        dataClient.removeListener(listener)
        Log.i(TAG, "Removed DataClient listener")
    }

    private fun handle(item: DataItem, fromListener: Boolean) {
        when (item.uri.path) {
            DataLayerPaths.STATUS -> {
                if (fromListener) {
                    statusSeenFromListener = true
                } else if (statusSeenFromListener) {
                    return
                }
                onStatus(decodeStatus(DataMapItem.fromDataItem(item).dataMap.toStatusPayload()))
            }
            DataLayerPaths.MAP -> {
                if (fromListener) {
                    mapSeenFromListener = true
                } else if (mapSeenFromListener) {
                    return
                }
                loadMap(DataMapItem.fromDataItem(item).dataMap)
            }
            DataLayerPaths.RELEASE ->
                if (fromListener) {
                    val dataMap = DataMapItem.fromDataItem(item).dataMap
                    onRelease(dataMap.getLong(ReleaseKeys.UPDATED_AT))
                }
            DataLayerPaths.SOS_ACK ->
                if (fromListener) {
                    val dataMap = DataMapItem.fromDataItem(item).dataMap
                    onSosAck(dataMap.getLong(SosAckKeys.TRIGGERED_AT))
                }
            DataLayerPaths.RISK_CHECK ->
                if (fromListener) {
                    onRiskCheck(DataMapItem.fromDataItem(item).dataMap.toRiskCheck())
                }
            DataLayerPaths.ROUTE_DEVIATION_CHECK ->
                if (fromListener) {
                    onRouteDeviationCheck(
                        DataMapItem.fromDataItem(item).dataMap.toRouteDeviationCheck(),
                    )
                }
            DataLayerPaths.SOS_CONFIRM -> {
                val confirm = DataMapItem.fromDataItem(item).dataMap.toSosConfirm()
                val stillOpen =
                    confirm.state == SosConfirmStates.OPEN &&
                        isSosConfirmFresh(confirm.updatedAt, System.currentTimeMillis())
                if (fromListener || stillOpen) {
                    onSosConfirm(confirm)
                } else {
                    onSosConfirm(confirm.copy(state = SosConfirmStates.SYNC))
                }
            }
        }
    }

    private fun loadMap(dataMap: DataMap) {
        val requestId = ++mapRequestId
        scope.launch {
            val image = loadMapImage(context, dataMap) ?: return@launch
            // 그 사이에 더 새 지도가 왔다면 이 결과는 낡았다.
            if (requestId == mapRequestId) onMapImage(image)
        }
    }
}
