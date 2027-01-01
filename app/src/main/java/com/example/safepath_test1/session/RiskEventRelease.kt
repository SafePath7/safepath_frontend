package com.example.safepath_test1.session

import android.content.Context
import android.util.Log
import com.example.safepath_test1.api.BackendRepository
import com.example.safepath_test1.api.RiskEventDetail
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private const val TAG = "RiskEventRelease"

/** "괜찮아요"로 이전 이벤트를 닫는 데 실패했을 때 다시 시도하기까지 기다리는 시간. 70초 무응답 확정보다 짧게 끝난다. */
private val DISMISS_RETRY_DELAYS_MS = longArrayOf(0L, 2_000L, 5_000L, 10_000L)

/** 위험을 해제할 때 바꿀 이벤트 ID. [toDismiss]는 닫고(DISMISSED), [toResolve]는 해결 처리(RESOLVED)한다. */
internal data class RiskReleaseTargets(val toDismiss: List<Long>, val toResolve: List<Long>)

/**
 * [releasedAtMs](epoch ms)에 위험을 해제할 때 바꿀 이벤트를 고른다.
 * 확정된(CONFIRMED) 이벤트는 모두 해결 처리하고, 해제 전에 감지됐지만 답이 없는 AI 이벤트는 닫는다.
 */
internal fun riskReleaseTargets(
    events: List<RiskEventDetail>,
    sessionId: String,
    releasedAtMs: Long,
): RiskReleaseTargets = RiskReleaseTargets(
    toDismiss = riskEventsAnsweredAsSafe(events, sessionId, releasedAtMs),
    toResolve = events.filter { it.sessionId == sessionId && it.status == "CONFIRMED" }.map { it.id },
)

/**
 * 사용자가 위험 상황을 해제했다고 서버에 알린다. 바뀐 이벤트의 상태를 돌려준다.
 *
 * 세션에 CONFIRMED가 남아 있으면 워치 질문과 무응답 확정이 계속 멈춰 있으므로(RiskEventTimeout.kt),
 * 해제할 때 RESOLVED로 바꿔야 다음 위험을 다시 묻는다.
 * PENDING을 먼저 닫는다. CONFIRMED를 먼저 풀면 그 사이에 남은 PENDING의 70초가 다시 시작될 수 있다.
 *
 * 실패하면 예외를 그대로 던진다. 다시 부르면 아직 바뀌지 않은 이벤트부터 이어서 처리한다.
 */
internal suspend fun releaseConfirmedRisk(
    context: Context,
    repository: BackendRepository,
    uid: String,
    sessionId: String,
    releasedAtMs: Long,
): Map<Long, String> {
    val targets = riskReleaseTargets(repository.riskEvents(sessionId = sessionId), sessionId, releasedAtMs)
    val changed = mutableMapOf<Long, String>()
    for (eventId in targets.toDismiss) {
        changed[eventId] =
            updateRiskEventIfPending(context, repository, uid, sessionId, eventId, "DISMISSED").serverStatus
    }
    for (eventId in targets.toResolve) {
        check(FirebaseAuth.getInstance().currentUser?.uid == uid) { "로그인 계정이 변경되었습니다." }
        val status = repository.updateRiskEventStatus(eventId, "RESOLVED").status
        check(status == "RESOLVED") { "위험 상태를 해제하지 못했습니다." }
        changed[eventId] = status
        clearConfirmedRecordingEvent(uid, sessionId, eventId)
    }
    Log.i(TAG, "Risk released dismissed=${targets.toDismiss} resolved=${targets.toResolve}")
    return changed
}

/**
 * 폰 질문에서 [answeredAtMs]에 "괜찮아요"라고 답한 뒤, 그 전에 감지된 이벤트도 닫는다.
 * 닫지 못하면 70초 뒤 무응답으로 확정돼 보호자에게 알림이 가므로, 실패하면 몇 번 더 시도한다.
 */
internal suspend fun dismissEarlierRiskEventsWithRetry(
    context: Context,
    repository: BackendRepository,
    uid: String,
    sessionId: String,
    answeredAtMs: Long,
) {
    for (waitMs in DISMISS_RETRY_DELAYS_MS) {
        if (waitMs > 0L) delay(waitMs)
        try {
            dismissRiskEventsAnsweredAsSafe(context, repository, uid, sessionId, answeredAtMs)
            return
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not dismiss earlier risk events", e)
        }
    }
}
