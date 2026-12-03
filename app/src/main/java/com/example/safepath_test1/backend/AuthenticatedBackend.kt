package com.example.safepath_test1.api

import android.content.Context
import com.example.safepath_test1.BuildConfig
import com.example.safepath_test1.R
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.tasks.await
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

/** Shares authentication and transport setup while preserving each API's timeout. */
internal class AuthenticatedBackend(context: Context, private val readTimeoutSeconds: Long) {
    private val applicationContext = context.applicationContext
    private val auth: FirebaseAuth get() = FirebaseAuth.getInstance()

    /** [baseUrlRes]: 서버 주소 문자열 리소스. 기본은 백엔드이고, AI 서버(AiRepository)는 자기 주소를 넘긴다. */
    fun <T> createApi(type: Class<T>, baseUrlRes: Int = R.string.safepath_api_base_url): T {
        val url = checkedAccountBaseUrl(applicationContext.getString(baseUrlRes), BuildConfig.DEBUG)
        val client = OkHttpClient.Builder()
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(readTimeoutSeconds, TimeUnit.SECONDS)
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
            if (error.code() == 401 && auth.currentUser?.uid == uid) auth.signOut()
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
        if (error.code() != 401) throw error
        attempt(true)
    }
