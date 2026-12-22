package com.example.safepath_test1.api

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.safepath_test1.InternalNotificationActivity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private val notificationIdSeq = AtomicInteger(5000)

class SafePathMessagingService : FirebaseMessagingService() {
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onNewToken(token: String) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val onboarded = getSharedPreferences("safe_path_profile", MODE_PRIVATE).getString("onboarded_uid", null)
        if (onboarded != uid) return
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try { BackendRepository(applicationContext).registerToken(token) }
            catch (e: Exception) { Log.w("SafePathFCM", "Token registration failed", e) }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val notification = message.notification
        val type = message.data["type"]
        if (type == "SOS") {
            FirebaseAuth.getInstance().currentUser?.uid?.let { recipient ->
                val body = notification?.body ?: "긴급 SOS 요청이 도착했습니다."
                getSharedPreferences("guardian_sos", MODE_PRIVATE).edit().putString(recipient,
                    body + " · " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date())).apply()
            }
        }
        if (notification == null && type !in protectionNotificationTypes && type != GUARDIAN_REQUEST_NOTIFICATION_TYPE) return
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val guardianTag = if (type == GUARDIAN_REQUEST_NOTIFICATION_TYPE) {
            val uid = FirebaseAuth.getInstance().currentUser?.uid
            val requesterId = message.data["requesterId"]?.toLongOrNull()
            if (uid != null && requesterId != null) guardianRequestTag(uid, requesterId) else null
        } else null
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel("safepath_alerts", "SafePath 알림", NotificationManager.IMPORTANCE_HIGH))
        val intent = Intent(this, InternalNotificationActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra("type", type)
            .putExtra("sessionId", message.data["sessionId"])
            .putExtra("userId", message.data["userId"])
        val uniqueId = notificationIdSeq.incrementAndGet()
        val pending = PendingIntent.getActivity(this, uniqueId, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val title = notification?.title ?: when (type) {
            "SOS" -> "긴급 SOS 알림"
            "SESSION_STARTED" -> "안전귀가 시작"
            "SESSION_ENDED" -> "안전귀가 종료"
            GUARDIAN_REQUEST_NOTIFICATION_TYPE -> "보호자 연결 요청"
            else -> "위험 알림"
        }
        val body = notification?.body ?: "보호 대상자의 알림을 확인해 주세요."
        manager.notify(guardianTag, if (guardianTag == null) uniqueId else GUARDIAN_REQUEST_ID, NotificationCompat.Builder(this, "safepath_alerts")
            .setSmallIcon(android.R.drawable.ic_dialog_alert).setContentTitle(title)
            .setContentText(body).setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pending).setAutoCancel(true).setPriority(NotificationCompat.PRIORITY_HIGH).build())
    }
}

private const val GUARDIAN_REQUEST_ID = 4302

private fun guardianRequestTag(uid: String, requesterId: Long) = "guardian_request:$uid:$requesterId"

internal fun clearResolvedGuardianNotifications(
    context: Context,
    uid: String,
    userId: Long,
    rows: List<GuardianRegistration>,
) {
    val incoming = rows.filter { it.guardianId == userId }
    val pending = incoming.filter { it.status == "PENDING" }
    val pendingIds = pending.map { it.userId }.toSet()
    val resolved = incoming.filter { it.status != "PENDING" && it.userId !in pendingIds }
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    resolved.forEach { manager.cancel(guardianRequestTag(uid, it.userId), GUARDIAN_REQUEST_ID) }

    // Firebase displays notification messages itself when the app is in the background.
    val pendingNames = pending.map { it.userName }.toSet()
    val resolvedBodies = resolved.filter { it.userName !in pendingNames }
        .map { "${it.userName}님이 보호자 연결을 요청했습니다." }.toSet()
    manager.activeNotifications.forEach { active ->
        val extras = active.notification.extras
        if (active.tag?.startsWith("FCM-Notification:") == true &&
            extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() == "보호자 연결 요청" &&
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() in resolvedBodies
        ) {
            manager.cancel(active.tag, active.id)
        }
    }
}
