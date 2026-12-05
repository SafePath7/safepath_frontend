package com.example.safepath_test1.wear

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.safepath_test1.MainActivity
import com.example.safepath_test1.wear.comm.DataLayerPaths
import com.example.safepath_test1.wear.comm.SosKeys
import com.example.safepath_test1.wear.comm.SosRequestActions
import com.example.safepath_test1.wear.comm.SosRequestKeys
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService

private const val TAG = "WearSosRelayService"

private const val CHANNEL_ID = "safepath_sos"
private const val NOTIFICATION_ID = 2001
private const val CONFIRM_NOTIFICATION_ID = 2002

/**
 * 워치의 SOS 관련 신호(wear 모듈의 WatchSosSender)를 Wearable Data Layer로 받는다.
 *
 * - SOS_REQUEST: 워치 SOS 버튼의 확인 요청(열기·전송·취소). WearSosConfirm으로 SafePathMain의 SOS 확인 창·sendSos()에
 *   넘긴다. 서버(보호자 알림)에는 폰의 sendSos()만 보낸다.
 * - SOS: 위험 확인 질문의 도움 요청·시간 초과로 워치가 위험상황에 들어갔다는 신호. 보호자 알림은 위험 이벤트 확정으로
 *   백엔드가 보내므로 여기서는 폰에 알림을 띄우고, 워치에 답장(SOS_ACK)을 보내 "전달됨"을 보여 주게 한다.
 * 알림 방식은 워치 쪽 WatchLaunchListenerService의 "눌러서 열기" 대체 알림과 같다.
 */
class WearSosRelayService : WearableListenerService() {

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        for (event in dataEvents) {
            if (event.type != DataEvent.TYPE_CHANGED) continue
            if (event.dataItem.uri.path == DataLayerPaths.SOS_REQUEST) {
                handleSosRequest(DataMapItem.fromDataItem(event.dataItem).dataMap)
                continue
            }
            if (event.dataItem.uri.path != DataLayerPaths.SOS) continue

            val triggeredAt =
                DataMapItem.fromDataItem(event.dataItem).dataMap.getLong(SosKeys.TRIGGERED_AT)
            Log.i(TAG, "SOS received from watch triggeredAt=$triggeredAt")
            val requestedAt = System.currentTimeMillis()
            WatchAlertState.onSosReceived(requestedAt)
            showSosNotification(requestedAt)
            // 워치가 보낸 시각을 그대로 돌려줘야 워치가 어느 SOS에 대한 답장인지 안다. 값이 없으면 답장하지 않는다.
            if (triggeredAt > 0L) WearMessenger.sendSosAck(this, triggeredAt)
        }
    }

    /**
     * 워치의 SOS 확인 요청(열기·전송·취소)을 SafePathMain에 넘긴다(WearSosConfirm).
     * 서버 발송은 SafePathMain의 sendSos()가 한다.
     * 열기 요청이면 앱이 뒤에 있어도 사용자가 확인 창으로 들어올 수 있게 알림을 띄운다.
     */
    private fun handleSosRequest(dataMap: DataMap) {
        val action = dataMap.getString(SosRequestKeys.ACTION) ?: return
        val requestId = dataMap.getLong(SosRequestKeys.REQUEST_ID)
        Log.i(TAG, "SOS request received from watch action=$action requestId=$requestId")
        WearSosConfirm.onWatchRequest(action, requestId)
        if (action == SosRequestActions.OPEN) showConfirmNotification()
    }

    private fun showConfirmNotification() {
        try {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "SafePath SOS",
                        NotificationManager.IMPORTANCE_HIGH,
                    ),
                )
            }
            val contentIntent =
                Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
            val pendingIntent =
                PendingIntent.getActivity(
                    this,
                    1,
                    contentIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            val notification =
                NotificationCompat.Builder(this, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_dialog_alert)
                    .setContentTitle("보호자에게 SOS를 보낼까요?")
                    .setContentText("워치에서 SOS 버튼을 눌렀습니다. 탭해서 확인하세요")
                    .setContentIntent(pendingIntent)
                    .setAutoCancel(true)
                    .setTimeoutAfter(60_000L)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .build()
            manager.notify(CONFIRM_NOTIFICATION_ID, notification)
        } catch (e: Exception) {
            Log.e(TAG, "SOS confirm notification failed", e)
        }
    }

    private fun showSosNotification(requestedAt: Long) {
        // WatchLaunchListenerService.showFallbackNotification()과 같은 이유의 방어 코드다. onDataChanged() 안에서
        // 불려서 SecurityException(API 33+에서 설치 뒤 POST_NOTIFICATIONS 권한을 끈 경우)을 잡아 줄 호출자가 없고,
        // 여기서 예외가 새면 서비스 전체가 죽는다.
        try {
            val manager = getSystemService(NotificationManager::class.java) ?: return

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "SafePath SOS",
                        NotificationManager.IMPORTANCE_HIGH,
                    ),
                )
            }

            val contentIntent =
                Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    // 앱 프로세스가 죽었어도 알림을 누르면 위험 중 상태를 되살릴 수 있게 요청 시각을 싣는다.
                    putExtra(WatchAlertState.EXTRA_REQUESTED_AT, requestedAt)
                }
            val pendingIntent =
                PendingIntent.getActivity(
                    this,
                    0,
                    contentIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )

            val notification =
                NotificationCompat.Builder(this, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_dialog_alert)
                    .setContentTitle("SOS 수신")
                    .setContentText("워치에서 SOS 버튼이 눌렸습니다")
                    .setContentIntent(pendingIntent)
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .build()

            manager.notify(NOTIFICATION_ID, notification)
        } catch (e: Exception) {
            Log.e(TAG, "SOS notification failed", e)
        }
    }
}

/** 해제했을 때 폰에 남은 "SOS 수신" 알림을 지운다. */
internal fun cancelSosNotification(context: Context) {
    context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
}
