package com.example.safepath_test1.wear.sensors

import android.content.Context
import android.util.Log
import com.example.safepath_test1.wear.comm.DataLayerPaths
import com.example.safepath_test1.wear.comm.SosKeys
import com.example.safepath_test1.wear.comm.SosRequestKeys
import com.google.android.gms.wearable.Wearable

private const val TAG = "WatchSosSender"

/**
 * 워치의 SOS를 Wearable Data Layer로 짝지어진 폰에 보낸다. WatchVoiceSender, WearMessenger와 같은
 * DataClient 방식이다(MessageClient는 실기기 테스트에서 실패했다. 이유는 폰 쪽 WearMessenger 주석 참고).
 *
 * `triggeredAt`이 누를 때마다 달라서, 짧은 간격으로 두 번 눌러도 DataClient가 같은 내용으로 보고
 * 두 번째를 버리지 않는다.
 *
 * "SOS sent to phone" 로그는 워치의 Data Layer에 넣었다는 뜻이지 폰에 도착했다는 뜻이 아니다.
 * 도착은 폰의 답장(SOS_ACK)으로 안다. [triggeredAt]은 위험상황 화면의 요청 시각과 같은 값을 넘겨야
 * 답장이 어느 SOS의 것인지 맞출 수 있다.
 */
internal object WatchSosSender {

    fun send(context: Context, triggeredAt: Long) {
        DataLayerSender.putUrgent(
            context = context,
            path = DataLayerPaths.SOS,
            tag = TAG,
            failureMessage = "Failed to send SOS to phone",
            successMessage = "SOS sent to phone",
        ) {
            putLong(SosKeys.TRIGGERED_AT, triggeredAt)
        }
    }

    /**
     * 폰에 SOS 확인 요청([action]: SosRequestActions의 값)을 보낸다. 폰은 자기 SOS 확인 창과 같은 흐름으로 처리하고,
     * 서버 발송은 폰이 한다. [requestId]는 확인 창을 연 시각이고, 전송·취소는 그 값을 그대로 담는다.
     */
    fun sendRequest(context: Context, action: String, requestId: Long) {
        DataLayerSender.putUrgent(
            context = context,
            path = DataLayerPaths.SOS_REQUEST,
            tag = TAG,
            failureMessage = "Failed to send SOS request $action to phone",
            successMessage = "SOS request $action sent to phone requestId=$requestId",
        ) {
            putString(SosRequestKeys.ACTION, action)
            putLong(SosRequestKeys.REQUEST_ID, requestId)
            putLong(SosRequestKeys.REQUESTED_AT, System.currentTimeMillis())
        }
    }

    /**
     * 지금 연결된 폰이 있는지 [onResult]로 알린다(메인 스레드). 조회에 실패하면 연결 안 됨(false)으로 본다.
     * 연결이 없어도 SOS는 워치에 남아 있다가 연결되면 넘어간다. 이 결과는 화면에 그 사실을 알리는 데만 쓴다.
     */
    fun checkPhoneConnected(context: Context, onResult: (Boolean) -> Unit) {
        Wearable.getNodeClient(context)
            .connectedNodes
            .addOnSuccessListener { nodes ->
                val names = nodes.map { it.displayName }
                Log.i(TAG, "Connected phone check: ${nodes.size} node(s) $names")
                onResult(nodes.isNotEmpty())
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "Failed to check connected phone", e)
                onResult(false)
            }
    }
}
