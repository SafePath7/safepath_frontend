package com.example.safepath_test1.session

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.example.safepath_test1.api.BackendRepository
import com.example.safepath_test1.api.RiskEventDetail
import com.google.firebase.auth.FirebaseAuth
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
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

/**
 * 사용자가 직접 알린 이벤트 종류(SOS 버튼, 경로 이탈 질문 무응답).
 * AI가 감지한 위험이 아니라서 "괜찮아요" 답으로 함께 닫지 않는다.
 */
private val USER_RAISED_EVENT_TYPES = setOf("SOS", "ROUTE_TIMEOUT")

/** [updateRiskEventIfPending]의 결과. [applied]가 false면 바꾸지 않았고, [serverStatus]는 서버의 지금 상태다. */
internal data class RiskEventUpdate(val applied: Boolean, val serverStatus: String)

/**
 * 위험 이벤트 [eventId]가 지금 세션([sessionId])의 것이고 아직 답을 기다리는 중(PENDING)이면 [status]로 바꾼다.
 * 바꾸기 직전에 다시 조회하므로, 그 사이 워치나 폰에서 먼저 답했으면 그대로 둔다.
 * 확정(CONFIRMED)이 되면 이후 음성을 그 이벤트에 이어 올리도록 기록한다.
 *
 * [reopenDismissed]가 true면 닫힌(DISMISSED) 이벤트도 확정(CONFIRMED)으로 바꾼다.
 * 다른 질문의 "괜찮아요"로 함께 닫힌 이벤트에 "도움 요청"이 늦게 도착한 경우에 쓴다.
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
    reopenDismissed: Boolean = false,
): RiskEventUpdate {
    val event = repository.riskEvent(eventId)
    val canChange = event.status == "PENDING" ||
        (reopenDismissed && event.status == "DISMISSED" && status == "CONFIRMED")
    if (
        event.sessionId != sessionId ||
            !canChange ||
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

    /** 세던 시간을 모두 잊는다. 잊은 것이 있었으면 true. 다시 보이는 이벤트는 그때부터 새로 센다. */
    fun clear(): Boolean {
        val hadAny = firstSeenAt.isNotEmpty()
        firstSeenAt.clear()
        return hadAny
    }
}

/**
 * 이번 세션의 위험 이벤트 조회 결과([events]) 중 [PENDING_RISK_TIMEOUT_MS] 넘게 답이 없는 것을 확정한다.
 * 워치에서 감지한 위험(워치 질문)과 폰에서 감지한 위험(폰 "괜찮으신가요?" 창)을 가리지 않는다.
 * 질문 화면이 닫히거나 워치가 꺼져 응답 없음이 전달되지 않아도, 이벤트가 PENDING에 멈추지 않게 한다.
 *
 * 보호자 알림이 겹치지 않도록 두 가지를 지킨다.
 * - 세션에 이미 확정(CONFIRMED)된 이벤트가 있으면 아무것도 확정하지 않는다. 그동안은 시간도 세지 않아서,
 *   위험이 해제된 뒤에 남아 있는 이벤트는 그때부터 다시 70초를 기다린다.
 * - 여러 이벤트가 함께 시간을 넘겨도 하나만 확정한다.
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
    val sessionEvents = events.filter { it.sessionId == sessionId }
    if (sessionEvents.any { it.status == "CONFIRMED" }) {
        if (tracker.clear()) Log.i(TAG, "Unanswered risk events on hold, session already confirmed")
        return
    }
    val pendingIds = sessionEvents.filter { it.status == "PENDING" }.map { it.id }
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
            // 하나가 확정되면 보호자에게 알림이 갔다. 나머지는 확정하지 않는다.
            if (result.serverStatus == "CONFIRMED") return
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

/**
 * [answeredAtMs](워치가 답한 시각, epoch ms)에 "괜찮아요"라고 답했을 때 함께 닫을 이벤트 ID를 고른다.
 * 이번 세션에서 답을 기다리는(PENDING) AI 감지 이벤트 중, 답하기 전에 감지된 것이다.
 * 감지 시각을 읽지 못한 이벤트는 고르지 않는다. 그런 이벤트는 무응답 처리로 넘어가 위험을 놓치지 않는다.
 */
internal fun riskEventsAnsweredAsSafe(
    events: List<RiskEventDetail>,
    sessionId: String,
    answeredAtMs: Long,
): List<Long> = events.filter { event ->
    val detectedAtMs = detectedAtMillis(event.detectedAt)
    event.sessionId == sessionId &&
        event.status == "PENDING" &&
        event.eventType !in USER_RAISED_EVENT_TYPES &&
        detectedAtMs != null &&
        detectedAtMs < answeredAtMs
}.map { it.id }

/** 서버가 보낸 감지 시각(UTC, "yyyy-MM-ddTHH:mm:ss…")을 epoch ms로 바꾼다. 초 아래는 버린다. */
private fun detectedAtMillis(value: String): Long? {
    val utc = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
        isLenient = false
    }
    return try {
        utc.parse(value.take(19))?.time
    } catch (e: ParseException) {
        null
    }
}

/**
 * 워치에서 [answeredAtMs]에 "괜찮아요"라고 답한 뒤에 부른다. 그 답은 그때까지의 상황에 대한 답이므로,
 * 질문이 뜨지 못한 채 남아 있는 이전 이벤트([riskEventsAnsweredAsSafe])도 닫는다(DISMISSED).
 * 닫지 않으면 그 이벤트들이 무응답으로 확정돼, 괜찮다고 답했는데도 보호자에게 알림이 간다.
 * 답한 뒤에 감지된 이벤트는 그대로 두어 새 질문을 받게 한다.
 *
 * 실패하면 예외를 그대로 던진다. 부르는 쪽(WearRiskRelayService)이 다시 시도한다.
 */
internal suspend fun dismissRiskEventsAnsweredAsSafe(
    context: Context,
    repository: BackendRepository,
    uid: String,
    sessionId: String,
    answeredAtMs: Long,
) {
    val events = repository.riskEvents(sessionId = sessionId)
    for (eventId in riskEventsAnsweredAsSafe(events, sessionId, answeredAtMs)) {
        val result =
            updateRiskEventIfPending(context, repository, uid, sessionId, eventId, "DISMISSED")
        if (result.applied) Log.i(TAG, "Earlier risk event dismissed eventId=$eventId")
    }
}
