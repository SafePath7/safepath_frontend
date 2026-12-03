package com.example.safepath_test1.wear

import android.content.Context
import android.location.LocationManager
import android.util.Log
import com.example.safepath_test1.api.AiAnalyzeRequest
import com.example.safepath_test1.api.AiLocation
import com.example.safepath_test1.api.AiRepository
import com.example.safepath_test1.session.DetectionSettingsStore
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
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
 *
 * - 귀가 세션 중에만 보낸다. 세션 ID는 앱이 세션을 시작할 때 저장한 값(backend_sessions)을 쓴다.
 * - 프로필의 감지 설정(음성·소리·움직임)이 모두 꺼져 있으면 보내지 않고, 움직임이 꺼져 있으면 motion을 뺀다.
 * - 폰에 도착한 지 5초가 넘은 창은 보내지 않는다.
 * - 창은 약 1초마다 오는데 분석이 밀리면 기다리는 창은 가장 최근 것 하나만 남긴다(CONFLATED).
 *   위험 판단은 지금 소리가 중요하고, 3초 창이 2초씩 겹쳐서 하나 건너뛰어도 소리가 비지 않는다.
 * - 실패해도 다음 창을 계속 보낸다. 같은 위험이면 AI 서버가 다음 창에서 이벤트 생성을 다시 시도한다.
 */
internal object WearAiUploader {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val windows = Channel<VoiceWindow>(Channel.CONFLATED)
    private val tracker = RiskEventTracker()
    private var repository: AiRepository? = null

    // 같은 이유로 계속 건너뛸 때 창마다 로그가 쌓이지 않도록, 이유가 바뀔 때만 남긴다.
    private var lastSkipReason: String? = null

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
        val settings = DetectionSettingsStore(context).read()
        if (!settings.voice && !settings.sound && !settings.motion) {
            return skip("detection is off in profile settings")
        }
        if (System.currentTimeMillis() - window.receivedAt > WINDOW_MAX_AGE_MS) {
            return skip("voice window is older than ${WINDOW_MAX_AGE_MS}ms")
        }
        lastSkipReason = null
        val motion =
            if (settings.motion) recentMotion.window(endAt = window.capturedAt) else emptyList()
        // 샘플이 없으면 필드를 빼야 한다(AI 명세).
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
            val result = repository(context).analyze(request)
            Log.i(
                TAG,
                "AI #${window.seq} score=${result.riskScore} type=${result.riskType} " +
                    "danger=${result.isDanger} event=${result.eventId}(${result.eventStatus}) " +
                    "motion=${motion.size} ${result.processingMs}ms",
            )
            val eventId = result.eventId
            if (eventId != null && tracker.shouldAsk(sessionId, eventId)) {
                val riskType = result.riskType ?: "UNKNOWN"
                WearMessenger.sendRiskCheck(context, eventId.toString(), riskType)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "AI analyze failed #${window.seq}", e)
        }
    }

    private fun skip(reason: String) {
        if (reason != lastSkipReason) Log.i(TAG, "Skip AI upload: $reason")
        lastSkipReason = reason
    }

    @Synchronized
    private fun repository(context: Context): AiRepository =
        repository ?: AiRepository(context).also { repository = it }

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
        } catch (e: SecurityException) {
            null
        }
}
