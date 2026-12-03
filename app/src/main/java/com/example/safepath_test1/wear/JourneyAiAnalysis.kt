package com.example.safepath_test1.wear

import android.content.Context
import android.util.Log
import com.example.safepath_test1.BuildConfig
import com.example.safepath_test1.R
import com.example.safepath_test1.api.checkedAccountBaseUrl
import com.example.safepath_test1.session.DetectionSettingsStore
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import okhttp3.MediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

internal object JourneyAiAnalysis {
    private const val TAG = "JourneyAiAnalysis"
    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()

    fun activeSession(context: Context): Pair<String, String>? {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return null
        val settings = DetectionSettingsStore(context).read()
        if (!settings.voice && !settings.sound && !settings.motion) return null
        val sessionId = context.getSharedPreferences("backend_sessions", Context.MODE_PRIVATE)
            .getString(uid, null) ?: return null
        return uid to sessionId
    }

    fun send(context: Context, session: Pair<String, String>, wav: ByteArray, seq: Long, capturedAt: Long) {
        try {
            val endpoint = checkedAccountBaseUrl(context.getString(R.string.safepath_ai_base_url), BuildConfig.DEBUG)
            val user = FirebaseAuth.getInstance().currentUser ?: return
            if (user.uid != session.first) return
            val token = Tasks.await(user.getIdToken(false), 5, TimeUnit.SECONDS).token ?: return
            if (activeSession(context) != session) return
            val body = MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("file", "journey.wav", RequestBody.create(MediaType.parse("audio/wav"), wav))
                .addFormDataPart("session_id", session.second)
                .addFormDataPart("captured_at", capturedAt.toString())
            if (seq >= 0) body.addFormDataPart("seq", seq.toString())
            if (DetectionSettingsStore(context).read().motion) {
                val samples = recentMotion.window(capturedAt).filter { it.tMs > 0 }
                if (samples.isNotEmpty()) body.addFormDataPart("motion", aiMotionJson(samples, AI_MOTION_SOURCE_WATCH))
            }
            val request = Request.Builder().url(endpoint.trimEnd('/') + "/api/ai/analyze")
                .header("Authorization", "Bearer $token")
                .post(body.build()).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "AI analysis returned HTTP " + response.code())
                    return
                }
                val result = JSONObject(response.body()?.string().orEmpty())
                if (result.optString("mode") != "model" || result.optString("event_status") in setOf("failed", "off")) {
                    Log.w(TAG, "AI analyzer is not operating in connected model mode")
                } else {
                    Log.d(TAG, "Model analysis completed; event status=" + result.optString("event_status"))
                }
            }
        } catch (error: Exception) {
            Log.w(TAG, "AI analysis failed: " + error.javaClass.simpleName)
        }
    }
}
