package com.example.safepath_test1.wear

import android.content.Context
import android.location.LocationManager
import android.util.Log
import com.example.safepath_test1.api.AiAnalyzeRequest
import com.example.safepath_test1.api.AiLocation
import com.example.safepath_test1.api.AiRepository
import com.example.safepath_test1.session.WatchDetectionSettings
import com.example.safepath_test1.session.confirmedRecordingEvent
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TAG = "WearAiUploader"

/** 이보다 오래된 폰 위치는 보내지 않는다(ms). */
private const val LOCATION_MAX_AGE_MS = 2 * 60_000L

/** 폰에 도착한 뒤 이보다 오래 기다린 창은 지금 상황이 아니라서 보내지 않는다(ms). */
private const val WINDOW_MAX_AGE_MS = 5_000L

/** 워치 음성 3초 창 하나. [wav]는 16kHz 모노 16bit WAV다. */
private class VoiceWindow(
    val context: Context,
    val wav: ByteArray,
    val seq: Long,
    val capturedAt: Long,
    val receivedAt: Long,
)

/**
 * 워치에서 온 음성 3초 창과 같은 구간의 움직임·폰 위치를 AI 서버(/api/ai/analyze)로 보내고,
 * 위험 이벤트가 새로 오면 워치에 확인 질문(RISK_CHECK)을 보낸다. 워치의 답은 WearRiskRelayService가 백엔드에 반영한다.
 */
internal object WearAiUploader {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val windows = Channel<VoiceWindow>(Channel.CONFLATED)
    private val tracker = RiskEventTracker()

    // 같은 이유로 계속 건너뛸 때 창마다 로그가 쌓이지 않도록, 이유가 바뀔 때만 남긴다.
    private var lastSkipReason: String? = null
    private var consecutiveFailures = 0

    init {
        scope.launch { for (window in windows) upload(window) }
    }

    /** 워치 음성 창 하나를 보낼 차례에 올린다. 부르는 쪽(WearVoiceRelayService)을 막지 않는다. */
    fun submit(context: Context, wav: ByteArray, seq: Long, capturedAt: Long, receivedAt: Long) {
        windows.trySend(VoiceWindow(context.applicationContext, wav, seq, capturedAt, receivedAt))
    }

    /** 지금 로그인한 사용자의 진행 중인 귀가 세션 ID. 없으면 null이다. */
    fun activeSessionId(context: Context): String? {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return null
        return context
            .getSharedPreferences("backend_sessions", Context.MODE_PRIVATE)
            .getString(uid, null)
    }

    private suspend fun upload(window: VoiceWindow) {
        val context = window.context
        val sessionId = activeSessionId(context) ?: return skip("no active backend session")
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        if (!WatchDetectionSettings(context, uid).enabled) {
            return skip("detection is off in profile settings")
        }
        if (System.currentTimeMillis() - window.receivedAt > WINDOW_MAX_AGE_MS) {
            return skip("voice window is older than ${WINDOW_MAX_AGE_MS}ms")
        }
        lastSkipReason = null
        val motion = recentMotion.window(endAt = window.capturedAt)
        val motionJson =
            if (motion.isEmpty()) null else aiMotionJson(motion, AI_MOTION_SOURCE_WATCH)
        val request =
            AiAnalyzeRequest(
                wav = window.wav,
                sessionId = sessionId,
                seq = window.seq,
                capturedAt = window.capturedAt,
                motionJson = motionJson,
                location = lastLocation(context),
            )
        try {
            val result = AiRepository(context).analyze(request)
            consecutiveFailures = 0
            Log.i(
                TAG,
                "AI #${window.seq} score=${result.riskScore} type=${result.riskType} " +
                    "danger=${result.isDanger} event=${result.eventId}(${result.eventStatus}) " +
                    "motion=${motion.size} ${result.processingMs}ms",
            )
            // Re-verify active session and user after async network round-trip.
            if (FirebaseAuth.getInstance().currentUser?.uid != uid || activeSessionId(context) != sessionId) {
                return
            }
            val eventId = result.eventId
            // event_status는 AI 서버의 값이다. created(새로 만듦)나 grouped(대기 중 이벤트에 묶음)면 답을 기다리는
            // 이벤트다. 백엔드 위험 이벤트의 상태(PENDING)와는 다른 값이라, 그것과 비교하면 질문이 나가지 않는다.
            val isPendingDanger = result.isDanger != false &&
                (result.eventStatus == null ||
                    result.eventStatus == "created" ||
                    result.eventStatus == "grouped")
            if (eventId != null && isPendingDanger && tracker.shouldAsk(sessionId, eventId)) {
                // 이미 위험으로 확정된 세션이면 보호자에게 알림이 간 상태다. 해제될 때까지 다시 묻지 않는다.
                if (confirmedRecordingEvent(context, uid, sessionId) != null) {
                    Log.i(TAG, "Risk check not sent eventId=$eventId, session already confirmed")
                } else {
                    val riskType = result.riskType ?: "UNKNOWN"
                    WearMessenger.sendRiskCheck(context, eventId.toString(), riskType)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            consecutiveFailures++
            val backoffMs = (2_000L * consecutiveFailures).coerceAtMost(30_000L)
            Log.w(TAG, "AI analyze failed #${window.seq}, backing off ${backoffMs}ms", e)
            delay(backoffMs)
        }
    }

    private fun skip(reason: String) {
        if (reason != lastSkipReason) Log.i(TAG, "Skip AI upload: $reason")
        lastSkipReason = reason
    }

    /** 폰이 알고 있는 마지막 위치. 권한이 없거나 오래됐으면 null이다. */
    private fun lastLocation(context: Context): AiLocation? =
        try {
            val manager = context.getSystemService(LocationManager::class.java) ?: return null
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .mapNotNull { manager.getLastKnownLocation(it) }
                .maxByOrNull { it.time }
                ?.takeIf { System.currentTimeMillis() - it.time <= LOCATION_MAX_AGE_MS }
                ?.let {
                    val accuracy = if (it.hasAccuracy()) it.accuracy else null
                    AiLocation(it.latitude, it.longitude, accuracy, it.time)
                }
        } catch (_: SecurityException) {
            null
        }
}
