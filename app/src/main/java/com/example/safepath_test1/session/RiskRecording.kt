package com.example.safepath_test1.session

import android.content.Context
import android.util.Log
import com.example.safepath_test1.api.BackendRepository
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

private data class RiskRecording(val uid: String, val sessionId: String, val eventId: Long)
private val recording = MutableStateFlow<RiskRecording?>(null)

internal fun isCurrentRecordingSession(context: Context, uid: String, sessionId: String): Boolean =
    FirebaseAuth.getInstance().currentUser?.uid == uid &&
        context.getSharedPreferences("backend_sessions", Context.MODE_PRIVATE).getString(uid, null) == sessionId

internal fun confirmedRecordingEvent(context: Context, uid: String, sessionId: String): Long? =
    recording.value?.takeIf {
        it.uid == uid && it.sessionId == sessionId && isCurrentRecordingSession(context, uid, sessionId)
    }?.eventId

internal fun noteConfirmedRecordingEvent(context: Context, uid: String, sessionId: String, eventId: Long) {
    if (isCurrentRecordingSession(context, uid, sessionId)) {
        recording.value = RiskRecording(uid, sessionId, eventId)
    }
}

/** 위험이 해제된 [eventId]를 지운다. 다음 조회를 기다리지 않고 바로 새 위험을 물을 수 있게 한다. */
internal fun clearConfirmedRecordingEvent(uid: String, sessionId: String, eventId: Long) {
    recording.compareAndSet(RiskRecording(uid, sessionId, eventId), null)
}

internal suspend fun monitorRiskRecording(context: Context, uid: String, sessionId: String) {
    val repository = BackendRepository(context)
    val pendingTracker = PendingRiskTracker()
    try {
        while (isCurrentRecordingSession(context, uid, sessionId)) {
            try {
                val beforeRequest = recording.value
                val events = repository.riskEvents(sessionId = sessionId)
                val confirmed = events.filter {
                    it.sessionId == sessionId && it.status == "CONFIRMED"
                }
                if (!isCurrentRecordingSession(context, uid, sessionId)) break
                val previous = confirmedRecordingEvent(context, uid, sessionId)
                val event = confirmed.firstOrNull { it.id == previous } ?: confirmed.maxByOrNull { it.id }
                recording.compareAndSet(beforeRequest, event?.let { RiskRecording(uid, sessionId, it.id) })
                // 오래 답이 없는 위험 이벤트는 여기서 확정한다(RiskEventTimeout.kt).
                confirmTimedOutRiskEvents(context, repository, uid, sessionId, events, pendingTracker)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w("RiskRecording", "Could not refresh confirmed event", error)
            }
            delay(3_000)
        }
    } finally {
        val previous = recording.value
        if (previous?.uid == uid && previous.sessionId == sessionId) recording.compareAndSet(previous, null)
    }
}
