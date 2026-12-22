package com.example.safepath_test1.session

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import com.example.safepath_test1.R
import com.example.safepath_test1.api.AuthenticatedBackend
import com.example.safepath_test1.wear.VOICE_BYTES_PER_SECOND
import com.example.safepath_test1.wear.VOICE_SAMPLE_RATE_HZ
import com.example.safepath_test1.wear.VoiceWindowBuffer
import com.example.safepath_test1.wear.pcm16ToWav
import com.google.firebase.auth.FirebaseAuth
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.HttpException
import retrofit2.http.Header
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part

internal data class PhoneVoiceState(
    val uid: String,
    val sessionId: String,
    val status: String,
    val riskEventId: Long? = null,
)

internal val phoneVoiceState = MutableStateFlow<PhoneVoiceState?>(null)

internal data class PhoneVoiceResult(
    @com.google.gson.annotations.SerializedName("session_id") val sessionId: String?,
    @com.google.gson.annotations.SerializedName("captured_at") val capturedAt: Long?,
    @com.google.gson.annotations.SerializedName("is_danger") val isDanger: Boolean?,
    @com.google.gson.annotations.SerializedName("mode") val mode: String?,
    @com.google.gson.annotations.SerializedName("event_id") val eventId: Long?,
)

internal interface PhoneVoiceAnalysisApi {
    @Multipart
    @POST("api/ai/analyze")
    suspend fun analyze(
        @Header("Authorization") authorization: String,
        @Part file: MultipartBody.Part,
        @Part("session_id") session: RequestBody,
        @Part("seq") sequence: RequestBody,
        @Part("captured_at") capturedAt: RequestBody,
        @Part("recording") recording: RequestBody?,
        @Part("event_id") eventId: RequestBody?,
    ): PhoneVoiceResult
}

internal suspend fun canUsePhoneMicrophone(context: Context): Boolean =
    try {
        withTimeoutOrNull(2_000) {
            Wearable.getNodeClient(context).connectedNodes.await().isEmpty()
        } != false
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        true
    }

private data class VoiceFrame(val sequence: Long, val capturedAt: Long, val pcm: ByteArray)

@SuppressLint("MissingPermission") // JourneyLocationService checks permission before starting.
internal suspend fun detectPhoneVoice(context: Context, uid: String, session: String) = coroutineScope {
    val auth = FirebaseAuth.getInstance()
    val user = auth.currentUser?.takeIf { it.uid == uid } ?: return@coroutineScope
    val api = AuthenticatedBackend(context, readTimeoutSeconds = 30)
        .createApi(PhoneVoiceAnalysisApi::class.java, R.string.safepath_ai_base_url)
    phoneVoiceState.value = PhoneVoiceState(uid, session, "CHECKING")
    val frames = Channel<VoiceFrame>(Channel.CONFLATED)
    val capture = launch(Dispatchers.IO) {
        val channel = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minimum = AudioRecord.getMinBufferSize(VOICE_SAMPLE_RATE_HZ, channel, encoding)
        check(minimum > 0) { "Unsupported phone microphone format" }
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.MIC, VOICE_SAMPLE_RATE_HZ, channel, encoding,
            maxOf(minimum, VOICE_BYTES_PER_SECOND * 2),
        )
        try {
            check(recorder.state == AudioRecord.STATE_INITIALIZED) { "Phone microphone unavailable" }
            recorder.startRecording()
            val chunk = ByteArray(VOICE_BYTES_PER_SECOND)
            // Read in ~200ms slices (even byte count for 16-bit PCM) so coroutine cancellation exits promptly.
            val readSliceBytes = (VOICE_BYTES_PER_SECOND / 5) and 1.inv()
            val window = VoiceWindowBuffer()
            var sequence = 0L
            while (true) {
                var offset = 0
                while (offset < chunk.size) {
                    ensureActive()
                    val toRead = minOf(readSliceBytes, chunk.size - offset)
                    val read = recorder.read(chunk, offset, toRead)
                    check(read > 0) { "Phone microphone read failed: $read" }
                    offset += read
                }
                val capturedAt = System.currentTimeMillis()
                val pcm = window.add(capturedAt, chunk)
                if (pcm.size == VOICE_BYTES_PER_SECOND * 3) {
                    frames.trySend(VoiceFrame(sequence++, capturedAt, pcm))
                }
            }
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
        }
    }
    val textType = MediaType.parse("text/plain")
    val wavType = MediaType.parse("audio/wav")
    var riskEventId: Long? = null
    withContext(Dispatchers.IO) {
        for (frame in frames) {
            if (auth.currentUser?.uid != uid) break
            if (System.currentTimeMillis() - frame.capturedAt > 5_000L) continue
            val file = MultipartBody.Part.createFormData(
                "file", "voice_${frame.capturedAt}.wav",
                RequestBody.create(wavType, pcm16ToWav(frame.pcm)),
            )
            suspend fun send(refresh: Boolean): PhoneVoiceResult? {
                val token = user.getIdToken(refresh).await().token ?: return null
                if (!canUsePhoneMicrophone(context) || !isCurrentRecordingSession(context, uid, session)) return null
                val confirmedEventId = confirmedRecordingEvent(context, uid, session)
                return api.analyze(
                    "Bearer $token", file, RequestBody.create(textType, session),
                    RequestBody.create(textType, frame.sequence.toString()),
                    RequestBody.create(textType, frame.capturedAt.toString()),
                    confirmedEventId?.let { RequestBody.create(textType, "1") },
                    confirmedEventId?.let { RequestBody.create(textType, it.toString()) },
                )
            }
            try {
                val result = try {
                    send(false)
                } catch (error: HttpException) {
                    if (error.code() != 401) throw error
                    send(true)
                }
                if (auth.currentUser?.uid == uid && result != null &&
                    result.sessionId == session && result.capturedAt == frame.capturedAt
                ) {
                    val status = when {
                        result.mode == "dummy" || result.isDanger == null -> "UNAVAILABLE"
                        result.isDanger && result.eventId != null -> {
                            riskEventId = result.eventId
                            "RISK_SUSPECTED"
                        }
                        result.isDanger -> "UNAVAILABLE"
                        else -> "SAFE"
                    }
                    phoneVoiceState.value = PhoneVoiceState(uid, session, status, riskEventId)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                phoneVoiceState.value = PhoneVoiceState(uid, session, "UNAVAILABLE", riskEventId)
                Log.w("PhoneVoiceDetection", "AI voice analysis request failed", error)
                delay(2_000L)
            }
        }
    }
    frames.cancel()
    capture.cancel()
}
