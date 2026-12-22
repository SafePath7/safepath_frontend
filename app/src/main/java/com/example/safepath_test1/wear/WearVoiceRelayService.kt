package com.example.safepath_test1.wear

import android.content.Context
import android.util.Log
import com.example.safepath_test1.wear.comm.DataLayerPaths
import com.example.safepath_test1.wear.comm.VoiceKeys
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

private const val TAG = "WearVoiceRelayService"

// 서비스 객체는 이벤트마다 새로 만들어질 수 있어서, 조각을 이어 붙이는 버퍼·디코더·작업 순서는 앱 프로세스 단위로 둔다.
// 디코더와 버퍼는 voiceExecutor 스레드에서만 만진다.
private var voiceWindow = VoiceWindowBuffer()
private var voiceGate = VoiceChunkGate()
private var voiceSessionId: String? = null
private val voiceDecoder = VoiceAacDecoder()
private val voiceExecutor = ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(3), ThreadPoolExecutor.DiscardOldestPolicy())
private var lastArrivalAt = 0L

/**
 * 워치(wear 모듈의 WatchVoiceRecorder + WatchVoiceSender)가 Wearable Data Layer로 보낸 음성 조각을 하나씩 받는다.
 *
 * 워치는 16kHz 모노 소리를 1초 단위로 AAC 압축해서 보낸다. 여기서 원본 소리(PCM)로 풀고, 조각을 이어 붙여
 * "최근 3초"를 만들고 WAV로 바꾼다. 밀려서 늦게 온 조각은 버린다(VoiceChunkGate).
 * 3초가 다 모인 창은 같은 구간의 움직임과 함께 AI 서버로 보낸다(WearAiUploader, 귀가 세션 중에만).
 * 귀가 세션이 바뀌면 이전 세션의 소리가 섞이지 않도록 버퍼·순번·디코더를 새로 시작한다.
 * 도착 간격과 빠진 조각을 로그로 남기고, 디버그 빌드에서만 테스트용 WAV 파일을 저장한다(VoiceDebugRecorder).
 */
internal fun releaseVoiceDecoder() {
    voiceExecutor.execute {
        voiceDecoder.release()
        voiceWindow = VoiceWindowBuffer()
        voiceGate = VoiceChunkGate()
        voiceSessionId = null
        lastArrivalAt = 0L
    }
}

class WearVoiceRelayService : WearableListenerService() {

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        val appContext = applicationContext
        for (event in dataEvents) {
            if (event.type != DataEvent.TYPE_CHANGED) continue
            if (event.dataItem.uri.path != DataLayerPaths.VOICE) continue

            val dataMap = DataMapItem.fromDataItem(event.dataItem).dataMap
            // 예전 워치 앱(첨부 파일 방식)이 보낸 조각은 여기서 null이 되어 건너뛴다.
            val bytes = dataMap.getByteArray(VoiceKeys.AUDIO) ?: continue
            val format = dataMap.getString(VoiceKeys.FORMAT, VoiceKeys.FORMAT_PCM16)
            val seq = dataMap.getLong(VoiceKeys.SEQ, -1L)
            val capturedAt = dataMap.getLong(VoiceKeys.CAPTURED_AT)
            val receivedAt = System.currentTimeMillis()

            // 압축 풀기·WAV 변환·파일 저장이 화면을 멈추지 않도록 별도 스레드 하나에서 순서대로 처리한다.
            voiceExecutor.execute { handleChunk(appContext, bytes, format, seq, capturedAt, receivedAt) }
        }
    }

    private fun handleChunk(
        appContext: Context,
        bytes: ByteArray,
        format: String,
        seq: Long,
        capturedAt: Long,
        receivedAt: Long,
    ) {
        val sessionId = WearAiUploader.activeSessionId(appContext)
        if (sessionId != voiceSessionId) {
            Log.i(TAG, "Voice buffers reset for session change")
            voiceDecoder.release()
            voiceWindow = VoiceWindowBuffer()
            voiceGate = VoiceChunkGate()
            voiceSessionId = sessionId
        }
        if (seq >= 0) {
            val decision = voiceGate.check(seq, capturedAt)
            if (!decision.accept) {
                Log.d(TAG, "Dropped voice chunk #$seq (${decision.reason})")
                return
            }
            if (decision.missing > 0) {
                Log.w(TAG, "Missing ${decision.missing} voice chunk(s) before #$seq")
            }
        }

        val pcm =
            try {
                if (format == VoiceKeys.FORMAT_AAC) voiceDecoder.decode(bytes) else bytes
            } catch (e: Exception) {
                Log.e(TAG, "Failed to decode voice chunk #$seq ($format)", e)
                voiceDecoder.release()
                return
            }

        val arrivalGap = if (lastArrivalAt == 0L) 0L else receivedAt - lastArrivalAt
        lastArrivalAt = receivedAt
        val window = voiceWindow.add(capturedAt, pcm)
        val wav = pcm16ToWav(window)
        // 도착 간격이 계속 1000ms 안팎이면 실시간으로 따라가고 있는 것이다.
        // delay는 폰과 워치 시계 차이가 섞여 있어 참고용이고, 늘어나는지만 보면 된다.
        Log.d(
            TAG,
            "Voice #$seq: $format ${bytes.size}B -> " +
                "${pcm.size * 1000L / VOICE_BYTES_PER_SECOND}ms, " +
                "arrival gap=${arrivalGap}ms, " +
                "window=${window.size * 1000L / VOICE_BYTES_PER_SECOND}ms, " +
                "watch->phone delay=${receivedAt - capturedAt}ms",
        )
        VoiceDebugRecorder.save(appContext, wav, capturedAt)
        // AI 명세는 최근 3초 창이다. 녹음을 막 시작해 3초가 안 모인 창과 순번이 없는 조각은 보내지 않는다.
        if (seq >= 0 && window.size >= VOICE_BYTES_PER_SECOND * 3) {
            WearAiUploader.submit(appContext, wav, seq, capturedAt, receivedAt)
        }
    }
}
