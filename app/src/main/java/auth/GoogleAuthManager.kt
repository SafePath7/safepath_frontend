package com.example.safepath_test1.auth

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.NoCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.CancellationException

class LoginCancelledException : Exception()

interface AuthRepository {
    suspend fun signInWithGoogle(): Result<Unit>
}

class GoogleAuthManager(private val context: Context) : AuthRepository {
    private val auth = FirebaseAuth.getInstance()
    private val credentialManager = CredentialManager.create(context)

    override suspend fun signInWithGoogle(): Result<Unit> {
        return try {
            val rawNonce = java.util.UUID.randomUUID().toString()
            val hashedNonce = java.security.MessageDigest.getInstance("SHA-256")
                .digest(rawNonce.toByteArray())
                .joinToString("") { "%02x".format(it) }
            val googleIdOption =
                GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(false)
                    .setServerClientId(
                        context.getString(com.example.safepath_test1.R.string.default_web_client_id)
                    )
                    .setNonce(hashedNonce)
                    .build()

            val request = GetCredentialRequest.Builder().addCredentialOption(googleIdOption).build()

            val result = credentialManager.getCredential(context = context, request = request)

            val credential = result.credential

            if (
                credential is CustomCredential &&
                    credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val googleCredential = GoogleIdTokenCredential.createFrom(credential.data)

                val firebaseCredential =
                    GoogleAuthProvider.getCredential(googleCredential.idToken, null)

                auth.signInWithCredential(firebaseCredential).await()

                Result.success(Unit)
            } else {
                Result.failure(IllegalStateException("Google credential이 아닙니다."))
            }
        } catch (e: GetCredentialCancellationException) {
            Result.failure(LoginCancelledException())
        } catch (e: CancellationException) {
            throw e
        } catch (e: NoCredentialException) {
            Result.failure(IllegalStateException("사용 가능한 Google 계정을 찾지 못했습니다.", e))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
