package com.example.safepath_test1.session

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.example.safepath_test1.api.BackendRepository
import com.example.safepath_test1.api.RiskEventDetail
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import retrofit2.HttpException

private const val TAG = "RiskEventTimeout"

/**
 * 답이 없는 위험 이벤트(PENDING)를 확정하기까지 기다리는 시간.
 * 워치는 보낸 지 35초 안의 질문까지 띄우고 거기서 30초를 새로 세므로, 늦으면 65초쯤에도 답이 올 수 있다.
 * 그보다 길게 잡아 답하려는 사용자를 앞지르지 않는다.
 */
internal const val PENDING_RISK_TIMEOUT_MS = 70_000L

/** 다시 시도해도 결과가 같을 HTTP 응답. 이런 이벤트는 바로 다시 시도하지 않는다. */
private val PERMANENT_HTTP_ERRORS = setOf(401, 403, 404, 409)

/** [updateRiskEventIfPending]의 결과. [applied]가 false면 바꾸지 않았고, [serverStatus]는 서버의 지금 상태다. */
internal data class RiskEventUpdate(val applied: Boolean, val serverStatus: String)

/**
 * 위험 이벤트 [eventId]가 지금 세션([sessionId])의 것이고 아직 답을 기다리는 중(PENDING)이면 [status]로 바꾼다.
 * 바꾸기 직전에 다시 조회하므로, 그 사이 워치나 폰에서 먼저 답했으면 그대로 둔다.
 * 확정(CONFIRMED)이 되면 이후 음성을 그 이벤트에 이어 올리도록 기록한다.
 *
 * 워치의 답(WearRiskRelayService)과 무응답 처리([confirmTimedOutRiskEvents])가 함께 쓴다.
 */
internal suspend fun updateRiskEventIfPending(
    context: Context,
    repository: BackendRepository,
    uid: String,
    sessionId: String,
    eventId: Long,
    status: String,
): RiskEventUpdate {
    val event = repository.riskEvent(eventId)
    if (
        event.sessionId != sessionId ||
            event.status != "PENDING" ||
            FirebaseAuth.getInstance().currentUser?.uid != uid
    ) {
        return RiskEventUpdate(applied = false, serverStatus = event.status)
    }
    val updated = repository.updateRiskEventStatus(eventId, status)
    if (updated.status == "CONFIRMED") {
        noteConfirmedRecordingEvent(context, uid, sessionId, eventId)
    }
    return RiskEventUpdate(applied = true, serverStatus = updated.status)
}

/**
 * 답을 기다리는 위험 이벤트를 처음 본 시각을 기억해 두고, 오래 답이 없는 이벤트를 고른다.
 * 시각은 서버의 감지 시각이 아니라 폰이 처음 본 때부터 센다. 서버와 폰의 시계 차이에 영향받지 않기 위해서다.
 */
internal class PendingRiskTracker(private val timeoutMs: Long = PENDING_RISK_TIMEOUT_MS) {
    private val firstSeenAt = mutableMapOf<Long, Long>()

    /**
     * 지금([now]) 답을 기다리는 이벤트 ID들([pendingIds]) 중 처음 본 지 [timeoutMs]가 지난 것을 돌려준다.
     * 더는 기다리는 중이 아닌 이벤트는 잊는다.
     */
    fun expired(pendingIds: Collection<Long>, now: Long): List<Long> {
        firstSeenAt.keys.retainAll(pendingIds.toSet())
        for (id in pendingIds) firstSeenAt.getOrPut(id) { now }
        return pendingIds.filter { now - firstSeenAt.getValue(it) >= timeoutMs }
    }

    /** [id]의 처리가 다시 해도 안 될 이유로 실패했다. [now]부터 기다린 것으로 보고 한참 뒤에 다시 본다. */
    fun retryLater(id: Long, now: Long) {
        if (id in firstSeenAt) firstSeenAt[id] = now
    }
}

/**
 * 이번 세션의 위험 이벤트 조회 결과([events]) 중 [PENDING_RISK_TIMEOUT_MS] 넘게 답이 없는 것을 확정한다.
 * 워치에서 감지한 위험(워치 질문)과 폰에서 감지한 위험(폰 "괜찮으신가요?" 창)을 가리지 않는다.
 * 질문 화면이 닫히거나 워치가 꺼져 응답 없음이 전달되지 않아도, 이벤트가 PENDING에 멈추지 않게 한다.
 *
 * 귀가 중 계속 도는 [monitorRiskRecording]이 조회할 때마다 부른다. 일시적인 실패는 다음 조회 때 다시 시도한다.
 */
internal suspend fun confirmTimedOutRiskEvents(
    context: Context,
    repository: BackendRepository,
    uid: String,
    sessionId: String,
    events: List<RiskEventDetail>,
    tracker: PendingRiskTracker,
    now: Long = SystemClock.elapsedRealtime(),
) {
    val pendingIds =
        events.filter { it.sessionId == sessionId && it.status == "PENDING" }.map { it.id }
    for (eventId in tracker.expired(pendingIds, now)) {
        try {
            val result =
                updateRiskEventIfPending(context, repository, uid, sessionId, eventId, "CONFIRMED")
            if (result.applied) {
                Log.i(TAG, "Unanswered risk event confirmed eventId=$eventId")
            } else {
                Log.i(
                    TAG,
                    "Unanswered risk event left as is eventId=$eventId " +
                        "serverStatus=${result.serverStatus}",
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            Log.w(TAG, "Confirming unanswered risk event failed HTTP ${e.code()}", e)
            if (e.code() in PERMANENT_HTTP_ERRORS) tracker.retryLater(eventId, now)
        } catch (e: Exception) {
            Log.w(TAG, "Confirming unanswered risk event failed, will retry", e)
        }
    }
}
