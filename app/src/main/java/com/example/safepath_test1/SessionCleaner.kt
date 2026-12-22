package com.example.safepath_test1

import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import com.example.safepath_test1.api.NotificationNavigation
import com.example.safepath_test1.friends.GuardianInviteLink
import com.example.safepath_test1.session.JourneyEndAuth
import com.example.safepath_test1.wear.WatchAlertState
import com.example.safepath_test1.wear.WearMapImageSender
import com.example.safepath_test1.wear.WearRouteDeviation
import com.example.safepath_test1.wear.WearSosConfirm
import com.example.safepath_test1.wear.cancelSosNotification
import com.example.safepath_test1.wear.recentMotion
import com.example.safepath_test1.wear.releaseVoiceDecoder
import kotlinx.coroutines.CancellationException

private const val TAG = "SessionCleaner"

/** Clears account-scoped in-memory and local state across all sign-out paths. */
internal object SessionCleaner {
    fun clearLocalState(context: Context) {
        val appContext = context.applicationContext
        GuardianInviteLink.clear(appContext)
        WatchAlertState.clear()
        WearSosConfirm.reset()
        WearRouteDeviation.reset()
        NotificationNavigation.clear()
        JourneyEndAuth.clear()
        recentMotion.clear()
        WearMapImageSender.reset()
        releaseVoiceDecoder()
        cancelSosNotification(appContext)
        appContext.getSharedPreferences("safe_path_profile", Context.MODE_PRIVATE).edit()
            .remove("onboarded_uid")
            .remove("user_name")
            .remove("user_phone")
            .apply()
        appContext.getSharedPreferences("guardian_sos", Context.MODE_PRIVATE).edit().clear().apply()
    }

    suspend fun clearCredentials(context: Context) {
        try {
            CredentialManager.create(context.applicationContext)
                .clearCredentialState(ClearCredentialStateRequest())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not clear credential state on logout", e)
        }
    }
}
