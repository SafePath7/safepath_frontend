package com.example.safepath_test1.api

import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal val protectionNotificationTypes = setOf("SOS", "RISK_EVENT_UPDATED", "SESSION_STARTED", "SESSION_ENDED")
internal const val GUARDIAN_REQUEST_NOTIFICATION_TYPE = "GUARDIAN_REQUEST"
/** Preserve a navigation request while the app restores the signed-in screen. */
internal class ProtectionTarget(val type: String, val sessionId: String?, val userId: Long?)
internal object NotificationNavigation {
    private val pending = MutableStateFlow<ProtectionTarget?>(null)
    val openProtection = pending.asStateFlow()
    private val pendingFriends = MutableStateFlow(false)
    val openFriends = pendingFriends.asStateFlow()

    fun accept(intent: Intent?) {
        val type = intent?.getStringExtra("type") ?: return
        when {
            type in protectionNotificationTypes -> {
                pending.value = ProtectionTarget(
                    type,
                    intent.getStringExtra("sessionId"),
                    intent.getStringExtra("userId")?.toLongOrNull(),
                )
                intent.removeExtra("type")
            }
            type == GUARDIAN_REQUEST_NOTIFICATION_TYPE -> {
                pendingFriends.value = true
                intent.removeExtra("type")
            }
        }
    }

    fun consume(target: ProtectionTarget) { pending.compareAndSet(target, null) }

    fun consumeFriends() { pendingFriends.value = false }

    fun clear() {
        pending.value = null
        pendingFriends.value = false
    }
}
