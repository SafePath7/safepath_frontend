package com.example.safepath_test1.wear

import android.util.Log
import com.example.safepath_test1.api.BackendRepository
import com.example.safepath_test1.session.confirmedRecordingEvent
import com.example.safepath_test1.session.dismissRiskEventsAnsweredAsSafe
import com.example.safepath_test1.session.updateRiskEventIfPending
import com.example.safepath_test1.wear.comm.DataLayerPaths
import com.example.safepath_test1.wear.comm.RiskAnswerKeys
import com.example.safepath_test1.wear.comm.RiskAnswers
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TAG = "WearRiskRelayService"

private val riskRelayScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

class WearRiskRelayService : WearableListenerService() {

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        val appContext = applicationContext
        for (event in dataEvents) {
            if (event.type != DataEvent.TYPE_CHANGED) continue
            if (event.dataItem.uri.path != DataLayerPaths.RISK_ANSWER) continue

            val dataMap = DataMapItem.fromDataItem(event.dataItem).dataMap
            val id = dataMap.getString(RiskAnswerKeys.EVENT_ID)?.toLongOrNull() ?: continue
            val answer = dataMap.getString(RiskAnswerKeys.ANSWER)
            val status = serverRiskStatus(answer) ?: continue
            val answeredAt = dataMap.getLong(RiskAnswerKeys.ANSWERED_AT)
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: continue
            val session = appContext.getSharedPreferences("backend_sessions", MODE_PRIVATE).getString(uid, null) ?: continue
            riskRelayScope.launch {
                // 이미 위험으로 확정된 세션이면 "응답 없음"으로 또 확정하지 않는다. 보호자 알림이 겹친다.
                // 직접 누른 "도움 요청"과 "괜찮아요"는 그대로 반영한다.
                if (
                    answer == RiskAnswers.NO_RESPONSE &&
                        confirmedRecordingEvent(appContext, uid, session) != null
                ) {
                    Log.i(TAG, "Risk answer skipped eventId=$id, session already confirmed")
                    return@launch
                }
                val repo = BackendRepository(appContext)
                val retryDelays = longArrayOf(0L, 2_000L, 5_000L, 10_000L)
                for (waitMs in retryDelays) {
                    if (waitMs > 0L) delay(waitMs)
                    try {
                        // PENDING이고 지금 세션의 이벤트일 때만 바꾼다(무응답 처리와 같은 함수).
                        // "도움 요청"만은 다른 답으로 이미 닫힌 이벤트여도 확정한다.
                        val result = updateRiskEventIfPending(
                            appContext,
                            repo,
                            uid,
                            session,
                            id,
                            status,
                            reopenDismissed = answer == RiskAnswers.HELP,
                        )
                        if (result.applied) {
                            Log.i(TAG, "Risk answer delivered eventId=$id status=$status")
                        } else {
                            Log.i(
                                TAG,
                                "Risk answer skipped eventId=$id " +
                                    "serverStatus=${result.serverStatus}",
                            )
                        }
                        // "괜찮아요"는 그때까지의 상황에 대한 답이다.
                        // 질문이 뜨지 못한 이전 이벤트도 함께 닫는다.
                        if (status == "DISMISSED" && result.serverStatus == "DISMISSED") {
                            dismissRiskEventsAnsweredAsSafe(
                                appContext,
                                repo,
                                uid,
                                session,
                                answeredAt,
                            )
                        }
                        break
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: retrofit2.HttpException) {
                        Log.w(TAG, "Risk answer delivery failed HTTP ${e.code()}", e)
                        if (e.code() in listOf(401, 403, 404, 409)) break
                    } catch (e: Exception) {
                        Log.w(TAG, "Risk answer delivery failed, will retry", e)
                    }
                }
            }
            Log.i(
                TAG,
                "Risk answer received from watch " +
                    "eventId=${dataMap.getString(RiskAnswerKeys.EVENT_ID)} " +
                    "answer=${dataMap.getString(RiskAnswerKeys.ANSWER)} " +
                    "answeredAt=${dataMap.getLong(RiskAnswerKeys.ANSWERED_AT)}",
            )
        }
    }
}

internal fun serverRiskStatus(answer: String?): String? = when (answer) {
    RiskAnswers.SAFE -> "DISMISSED"
    RiskAnswers.HELP, RiskAnswers.NO_RESPONSE -> "CONFIRMED"
    else -> null
}
