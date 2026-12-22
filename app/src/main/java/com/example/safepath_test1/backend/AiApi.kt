package com.example.safepath_test1.api

import android.content.Context
import android.util.Log
import com.example.safepath_test1.BuildConfig
import com.example.safepath_test1.R
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.gson.annotations.SerializedName
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import org.json.JSONObject
import retrofit2.HttpException
import retrofit2.http.Header
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part

private const val TAG = "AiRepository"

// AI 서버가 401 본문에 담는 토큰 만료 사유다.
private const val EXPIRED_TOKEN = "expired_token"

/**
 * AI 서버 POST /api/ai/analyze 응답 중 폰이 쓰는 값(AI 저장소 docs/api/README.md).
 * [eventId]가 있으면 AI 서버가 백엔드에 위험 이벤트(PENDING)를 이미 만들었거나 대기 중인 이벤트에 묶은 것이다.
 */
internal data class AiAnalyzeResult(
    @SerializedName("seq") val seq: Long?,
    @SerializedName("captured_at") val capturedAt: Long?,
    @SerializedName("event_id") val eventId: Long?,
    @SerializedName("event_status") val eventStatus: String?,
    @SerializedName("risk_score") val riskScore: Double?,
    @SerializedName("risk_type") val riskType: String?,
    @SerializedName("is_danger") val isDanger: Boolean?,
    @SerializedName("processing_ms") val processingMs: Long?,
)

/** 폰의 마지막 위치. AI 서버는 위험 이벤트의 근거 데이터로만 쓴다. */
internal data class AiLocation(
    val lat: Double,
    val lng: Double,
    val accuracyM: Float?,
    val at: Long,
)

/** /api/ai/analyze 한 번에 보내는 값. 음성 3초와 같은 구간의 움직임·위치를 함께 보낸다. */
internal class AiAnalyzeRequest(
    val wav: ByteArray,
    val sessionId: String,
    val seq: Long,
    val capturedAt: Long,
    val motionJson: String?,
    val location: AiLocation?,
)

internal interface AiApi {
    // null인 Part는 요청에서 빠진다. 선택 필드(motion, 위치)는 없을 때 null로 넘긴다.
    @Multipart
    @POST("api/ai/analyze")
    suspend fun analyze(
        @Header("Authorization") auth: String,
        @Part file: MultipartBody.Part,
        @Part("session_id") sessionId: RequestBody,
        @Part("seq") seq: RequestBody,
        @Part("captured_at") capturedAt: RequestBody,
        @Part("motion") motion: RequestBody?,
        @Part("lat") lat: RequestBody?,
        @Part("lng") lng: RequestBody?,
        @Part("accuracy_m") accuracyM: RequestBody?,
        @Part("location_at") locationAt: RequestBody?,
        @Part("recording") recording: RequestBody?,
        @Part("event_id") eventId: RequestBody?,
    ): AiAnalyzeResult
}

/**
 * AI 위험 분석 서버를 부른다. 백엔드와 같은 Firebase ID 토큰을 붙이고, AI 서버는 이 토큰을 그대로 백엔드에 넘긴다.
 *
 * 토큰은 AuthenticatedBackend.request를 쓰지 않고 여기서 직접 받는다. request는 401이면 로그아웃하는데,
 * AI 서버의 401은 토큰 만료일 수 있어서 바로 로그아웃시키면 안 된다.
 * 401 본문이 expired_token이면 토큰을 새로 받아 한 번만 다시 보낸다.
 * no_token·invalid_token이면 다시 보내지 않고 로그만 남긴다(로그인 상태 확인이 필요하다).
 */
internal class AiRepository(context: Context) {
    private val appContext = context.applicationContext
    // 세션 시작 직후 첫 분석은 10초를 넘기도 한다. 공개 Caddy가 60초까지 기다리므로 그 안에서 넉넉히 기다린다.
    private val backend = AuthenticatedBackend(appContext, readTimeoutSeconds = 30, writeTimeoutSeconds = 60)
    private val api: AiApi by lazy {
        backend.createApi(AiApi::class.java, R.string.safepath_ai_base_url)
    }

    suspend fun analyze(request: AiAnalyzeRequest): AiAnalyzeResult {
        val user = FirebaseAuth.getInstance().currentUser ?: error("로그인이 필요합니다.")
        return try {
            send(request, user.uid, idToken(user, forceRefresh = false))
        } catch (e: HttpException) {
            if (e.code() != 401) throw e
            val reason = peekErrorBody(e)
            if (!reason.contains(EXPIRED_TOKEN)) {
                Log.w(TAG, "AI rejected the token; check sign-in state")
                throw e
            }
            Log.i(TAG, "AI token expired; retrying once with a refreshed token")
            send(request, user.uid, idToken(user, forceRefresh = true))
        }
    }

    suspend fun uploadVoiceProfile(file: File): String {
        val base = checkedAccountBaseUrl(appContext.getString(R.string.safepath_ai_base_url), BuildConfig.DEBUG)
        val user = FirebaseAuth.getInstance().currentUser ?: error("로그인이 필요합니다.")
        val uid = user.uid
        suspend fun attempt(forceRefresh: Boolean): Pair<Int, String> {
            check(FirebaseAuth.getInstance().currentUser?.uid == uid) { "로그인 계정이 변경되었습니다." }
            val token = idToken(user, forceRefresh = forceRefresh)
            val body = MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("file", "voice.m4a", RequestBody.create(MediaType.parse("audio/mp4"), file)).build()
            val request = Request.Builder().url(base.trimEnd('/') + "/api/ai/voice-profiles")
                .header("Authorization", "Bearer $token").post(body).build()
            val client = SharedHttpClient.base.newBuilder()
                .readTimeout(90, TimeUnit.SECONDS)
                .writeTimeout(90, TimeUnit.SECONDS)
                .callTimeout(90, TimeUnit.SECONDS)
                .build()
            val call = client.newCall(request)
            return suspendCancellableCoroutine { cont ->
                cont.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (cont.isActive) cont.resumeWithException(e)
                    }
                    override fun onResponse(call: Call, response: Response) {
                        response.use { res ->
                            val text = runCatching { res.body()?.string().orEmpty() }.getOrDefault("")
                            if (cont.isActive) cont.resume(res.code() to text)
                        }
                    }
                })
            }
        }

        var (code, json) = attempt(forceRefresh = false)
        if (code == 401) {
            val retry = attempt(forceRefresh = true)
            code = retry.first
            json = retry.second
        }
        if (code !in 200..299) {
            error("등록 실패 (서버 응답 $code). 녹음을 확인하고 다시 시도해 주세요.")
        }
        check(FirebaseAuth.getInstance().currentUser?.uid == uid) { "로그인 계정이 변경되었습니다." }
        return JSONObject(json).optString("saved_to")
    }

    private fun peekErrorBody(e: HttpException): String = runCatching {
        val body = e.response()?.errorBody() ?: return ""
        val source = body.source()
        source.request(4097)
        @Suppress("DEPRECATION")
        val buffer = source.buffer()
        val size = minOf(buffer.size(), 4096L)
        buffer.clone().readUtf8(size)
    }.getOrDefault("")

    private suspend fun idToken(user: FirebaseUser, forceRefresh: Boolean): String =
        user.getIdToken(forceRefresh).await().token ?: error("로그인 인증을 확인할 수 없습니다.")

    private suspend fun send(request: AiAnalyzeRequest, uid: String, token: String): AiAnalyzeResult {
        if (!com.example.safepath_test1.session.isCurrentRecordingSession(appContext, uid, request.sessionId)) {
            error("Journey is no longer active")
        }
        val event = com.example.safepath_test1.session.confirmedRecordingEvent(appContext, uid, request.sessionId)
        val file =
            MultipartBody.Part.createFormData(
                "file",
                "voice_${request.capturedAt}.wav",
                RequestBody.create(MediaType.parse("audio/wav"), request.wav),
            )
        val location = request.location
        return api.analyze(
            auth = "Bearer $token",
            file = file,
            sessionId = text(request.sessionId),
            seq = text(request.seq.toString()),
            capturedAt = text(request.capturedAt.toString()),
            motion = request.motionJson?.let(::text),
            lat = location?.let { text(it.lat.toString()) },
            lng = location?.let { text(it.lng.toString()) },
            accuracyM = location?.accuracyM?.let { text(it.toString()) },
            locationAt = location?.let { text(it.at.toString()) },
            recording = event?.let { text("1") },
            eventId = event?.let { text(it.toString()) },
        )
    }

    private fun text(value: String): RequestBody =
        RequestBody.create(MediaType.parse("text/plain"), value)
}
