package com.example.safepath_test1

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.safepath_test1.friends.GuardianInviteLink
import com.example.safepath_test1.wear.WatchAlertState
import com.example.safepath_test1.wear.WatchLauncher

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle =
                SystemBarStyle.light(scrim = Color.TRANSPARENT, darkScrim = Color.TRANSPARENT),
            navigationBarStyle =
                SystemBarStyle.light(scrim = Color.TRANSPARENT, darkScrim = Color.TRANSPARENT),
        )
        // 화면 회전 등으로 다시 만들어진 경우에는 이미 처리한 알림 정보를 다시 읽지 않는다.
        // 내부 알림·워치 SOS extra는 non-exported InternalNotificationActivity를 통해서만 신뢰하고,
        // exported MainActivity에서는 시스템 FCM 백그라운드 알림(google.message_id 포함)만 수용한다.
        if (savedInstanceState == null) acceptSystemFcmIntent(intent)
        GuardianInviteLink.restore(this)
        if (savedInstanceState == null) GuardianInviteLink.receive(this, intent)
        setContent { SafePathApp() }
        WatchLauncher.launchIfWatchConnected(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        GuardianInviteLink.receive(this, intent)
        acceptSystemFcmIntent(intent)
    }

    private fun acceptSystemFcmIntent(intent: Intent?) {
        if (intent == null) return
        if (!intent.getStringExtra("google.message_id").isNullOrBlank()) {
            com.example.safepath_test1.api.NotificationNavigation.accept(intent)
        }
    }
}
