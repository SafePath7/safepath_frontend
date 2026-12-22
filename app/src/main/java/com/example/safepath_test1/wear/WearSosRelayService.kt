package com.example.safepath_test1.wear

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.safepath_test1.InternalNotificationActivity
import com.example.safepath_test1.api.BackendRepository
import com.example.safepath_test1.api.RiskEventRequest
import com.example.safepath_test1.session.noteConfirmedRecordingEvent
import com.example.safepath_test1.wear.comm.DataLayerPaths
import com.example.safepath_test1.wear.comm.SosConfirmStates
import com.example.safepath_test1.wear.comm.SosKeys
import com.example.safepath_test1.wear.comm.SosRequestActions
import com.example.safepath_test1.wear.comm.SosRequestKeys
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService
import com.google.firebase.auth.FirebaseAuth
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TAG = "WearSosRelayService"

private const val CHANNEL_ID = "safepath_sos"
private const val NOTIFICATION_ID = 2001
private const val CONFIRM_NOTIFICATION_ID = 2002

private val sosDispatchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/**
 * 워치의 SOS 관련 신호(wear 모듈의 WatchSosSender)를 Wearable Data Layer로 받는다.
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
            if (triggeredAt > 0L) WearMessenger.sendSosAck(this, triggeredAt)
        }
    }

    private fun handleSosRequest(dataMap: DataMap) {
        val action = dataMap.getString(SosRequestKeys.ACTION) ?: return
        val requestId = dataMap.getLong(SosRequestKeys.REQUEST_ID)
        Log.i(TAG, "SOS request received from watch action=$action requestId=$requestId")
        when (action) {
            SosRequestActions.OPEN -> {
                WearSosConfirm.onWatchRequest(action, requestId)
                showConfirmNotification()
            }
            SosRequestActions.CANCEL -> {
                cancelConfirmNotification(applicationContext)
                WearSosConfirm.onWatchRequest(action, requestId)
            }
            SosRequestActions.SEND -> {
                cancelConfirmNotification(applicationContext)
                if (WearSosConfirm.isUiAttached()) {
                    WearSosConfirm.onWatchRequest(action, requestId)
                } else {
                    dispatchSosInBackground(applicationContext, requestId)
                }
            }
            else -> WearSosConfirm.onWatchRequest(action, requestId)
        }
    }

    private fun dispatchSosInBackground(appContext: Context, requestId: Long) {
        if (!WearSosConfirm.claimSendRequest(requestId)) return
        sosDispatchScope.launch {
            val uid = FirebaseAuth.getInstance().currentUser?.uid
            if (uid == null) {
                WearMessenger.sendSosConfirm(appContext, requestId, SosConfirmStates.FAILED, blocked = false)
                return@launch
            }
            val session = appContext.getSharedPreferences("backend_sessions", MODE_PRIVATE).getString(uid, null)
            val repo = BackendRepository(appContext)
            val eventKey = UUID.nameUUIDFromBytes("watch-sos:$uid:$requestId".toByteArray()).toString()
            val detectedAt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }.format(Date())
            val retryDelays = longArrayOf(0L, 2_000L, 5_000L)
            var delivered = false
            var createdEventId: Long? = null
            for (waitMs in retryDelays) {
                if (waitMs > 0L) delay(waitMs)
                try {
                    if (session != null) {
                        val eventId = createdEventId ?: repo.createRiskEvent(
                            RiskEventRequest(
                                sessionId = session,
                                eventType = "SOS",
                                description = "귀가 중 사용자가 워치에서 SOS를 요청했습니다.",
                                detectedAt = detectedAt,
                                eventKey = eventKey,
                            ),
                        ).id.also { createdEventId = it }
                        val updated = repo.updateRiskEventStatus(eventId, "CONFIRMED")
                        if (updated.status == "CONFIRMED") {
                            noteConfirmedRecordingEvent(appContext, uid, session, eventId)
                            delivered = true
                            break
                        }
                    } else {
                        val result = repo.sos()
                        if (result.successCount > 0) {
                            delivered = true
                            break
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: retrofit2.HttpException) {
                    Log.w(TAG, "Background watch SOS failed HTTP ${e.code()}", e)
                    if (e.code() in listOf(401, 403, 404)) break
                } catch (e: Exception) {
                    Log.w(TAG, "Background watch SOS failed", e)
                }
            }
            if (delivered) {
                val now = System.currentTimeMillis()
                WatchAlertState.onSosReceived(now)
                showSosNotification(now)
                WearMessenger.sendSosConfirm(appContext, requestId, SosConfirmStates.SENT, blocked = true)
            } else {
                WearMessenger.sendSosConfirm(appContext, requestId, SosConfirmStates.FAILED, blocked = false)
            }
        }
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
                Intent(this, InternalNotificationActivity::class.java).apply {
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
                Intent(this, InternalNotificationActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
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

private fun cancelConfirmNotification(context: Context) {
    context.getSystemService(NotificationManager::class.java)?.cancel(CONFIRM_NOTIFICATION_ID)
}

/** 해제했을 때 폰에 남은 "SOS 수신"·확인 알림을 지운다. */
internal fun cancelSosNotification(context: Context) {
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    manager.cancel(NOTIFICATION_ID)
    manager.cancel(CONFIRM_NOTIFICATION_ID)
}
