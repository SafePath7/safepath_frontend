package com.example.safepath_test1.wear

import android.util.Log
import com.example.safepath_test1.api.BackendRepository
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
            val status = serverRiskStatus(dataMap.getString(RiskAnswerKeys.ANSWER)) ?: continue
            val uid = FirebaseAuth.getInstance().currentUser?.uid ?: continue
            val session = appContext.getSharedPreferences("backend_sessions", MODE_PRIVATE).getString(uid, null) ?: continue
            riskRelayScope.launch {
                val repo = BackendRepository(appContext)
                val retryDelays = longArrayOf(0L, 2_000L, 5_000L, 10_000L)
                for (waitMs in retryDelays) {
                    if (waitMs > 0L) delay(waitMs)
                    try {
                        val riskEvent = repo.riskEvent(id)
                        if (riskEvent.sessionId == session && riskEvent.status == "PENDING" &&
                            FirebaseAuth.getInstance().currentUser?.uid == uid
                        ) {
                            val updated = repo.updateRiskEventStatus(id, status)
                            if (updated.status == "CONFIRMED") {
                                com.example.safepath_test1.session.noteConfirmedRecordingEvent(appContext, uid, session, id)
                            }
                            Log.i(TAG, "Risk answer delivered eventId=$id status=$status")
                        } else {
                            Log.i(TAG, "Risk answer skipped eventId=$id serverStatus=${riskEvent.status}")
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
