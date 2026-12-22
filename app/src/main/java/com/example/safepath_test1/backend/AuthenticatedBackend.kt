package com.example.safepath_test1.api

import android.content.Context
import com.example.safepath_test1.BuildConfig
import com.example.safepath_test1.R
import com.example.safepath_test1.SessionCleaner
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.tasks.await
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

/** Process-wide shared OkHttpClient so derived clients reuse the connection pool and dispatcher. */
internal object SharedHttpClient {
    val base: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}

/** Shares authentication and transport setup while preserving each API's timeout. */
internal class AuthenticatedBackend(
    context: Context,
    private val readTimeoutSeconds: Long,
    private val writeTimeoutSeconds: Long = 15,
) {
    private val applicationContext = context.applicationContext
    private val auth: FirebaseAuth get() = FirebaseAuth.getInstance()

    fun <T> createApi(type: Class<T>, baseUrlResource: Int = R.string.safepath_api_base_url): T {
        val url = checkedAccountBaseUrl(applicationContext.getString(baseUrlResource), BuildConfig.DEBUG)
        val client = SharedHttpClient.base.newBuilder()
            .readTimeout(readTimeoutSeconds, TimeUnit.SECONDS)
            .writeTimeout(writeTimeoutSeconds, TimeUnit.SECONDS)
            .build()
        return Retrofit.Builder().baseUrl(url).client(client)
            .addConverterFactory(GsonConverterFactory.create()).build().create(type)
    }

    suspend fun <T> request(forceRefresh: Boolean = false, block: suspend (String) -> T): T {
        val user = auth.currentUser ?: error("로그인이 필요합니다.")
        val uid = user.uid
        fun checkAccount() = check(auth.currentUser?.uid == uid) { "로그인 계정이 변경되었습니다." }
        val result = try {
            retryUnauthorized(forceRefresh) { refresh ->
                checkAccount()
                val token = user.getIdToken(refresh).await().token ?: error("로그인 인증을 확인할 수 없습니다.")
                checkAccount()
                block("Bearer $token")
            }
        } catch (error: HttpException) {
            if (error.code() == 401 && auth.currentUser?.uid == uid) {
                val activeJourney = applicationContext
                    .getSharedPreferences("backend_sessions", Context.MODE_PRIVATE)
                    .getString(uid, null) != null
                // Do not terminate an active safety journey on a background/transient 401.
                if (!activeJourney) {
                    SessionCleaner.clearLocalState(applicationContext)
                    auth.signOut()
                }
            }
            throw error
        }
        check(auth.currentUser?.uid == uid) { "로그인 계정이 변경되었습니다." }
        return result
    }
}

internal suspend fun <T> retryUnauthorized(forceRefresh: Boolean, attempt: suspend (Boolean) -> T): T =
    try {
        attempt(forceRefresh)
    } catch (error: HttpException) {
        if (error.code() != 401 || forceRefresh) throw error
        attempt(true)
    }
