package com.example.safepath_test1

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import com.example.safepath_test1.api.NotificationNavigation
import com.example.safepath_test1.wear.WatchAlertState

/**
 * Non-exported trampoline for app-created notifications so untrusted third-party apps
 * cannot spoof internal notification or watch-SOS extras into the exported launcher Activity.
 */
class InternalNotificationActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleInternalIntent(intent)
        startActivity(
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
        )
        finish()
    }

    private fun handleInternalIntent(intent: Intent?) {
        if (intent == null) return
        val requestedAt = intent.getLongExtra(WatchAlertState.EXTRA_REQUESTED_AT, 0L)
        if (requestedAt > 0L) {
            WatchAlertState.restore(requestedAt)
            intent.removeExtra(WatchAlertState.EXTRA_REQUESTED_AT)
        }
        NotificationNavigation.accept(intent)
    }
}
