package com.example.safepath_test1.wear

import android.app.Activity
import android.content.Context
import android.os.Build
import com.example.safepath_test1.session.BiometricSessionSigner
import com.example.safepath_test1.session.JourneyEndAuth
import java.security.SecureRandom

/** 위험상황 해제 때 본인 확인을 어떤 방법으로 할지. */
internal enum class ReleaseAuthMethod {
    /** 확인할 대상이 없어 확인하지 않는다. */
    NONE,

    /** 생체인증. */
    BIOMETRIC,

    /** 세션 PIN 4자리. */
    PIN,
}

/**
 * 기본은 생체인증이고, 생체인증이 안 되는 폰은 세션 PIN을 쓴다.
 * 세션이 없으면 확인할 키도 PIN도 없어서 확인하지 않는다.
 */
internal fun chooseReleaseAuth(hasSession: Boolean, biometricReady: Boolean): ReleaseAuthMethod =
    when {
        !hasSession -> ReleaseAuthMethod.NONE
        biometricReady -> ReleaseAuthMethod.BIOMETRIC
        else -> ReleaseAuthMethod.PIN
    }

/** 현재 활성 세션의 등록된 인증 수단에 따라 해제 확인 방법을 결정한다. */
internal fun releaseAuthMethod(context: Context): ReleaseAuthMethod {
    val hasBiometricKey = JourneyEndAuth.biometricKeyAlias != null && BiometricSessionSigner.isAvailable(context)
    val hasSessionAuth = hasBiometricKey || JourneyEndAuth.hasPin
    return chooseReleaseAuth(
        hasSession = hasSessionAuth,
        biometricReady = hasBiometricKey,
    )
}

/**
 * 해제 직전에 본인 확인을 하고 결과를 [onResult]로 알린다. true일 때만 해제 신호를 보낸다.
 * PIN 방식인 경우 호출 측에서 PIN 다이얼로그를 띄운 뒤 [JourneyEndAuth.verifyEndPin]으로 확인한다.
 */
internal fun authenticateRelease(activity: Activity, onResult: (Boolean) -> Unit) {
    when (releaseAuthMethod(activity)) {
        ReleaseAuthMethod.NONE -> onResult(true)
        ReleaseAuthMethod.BIOMETRIC -> {
            val alias = JourneyEndAuth.biometricKeyAlias
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && alias != null) {
                val challenge = ByteArray(32).also { SecureRandom().nextBytes(it) }
                BiometricSessionSigner.signChallenge(
                    activity = activity,
                    keyAlias = alias,
                    challenge = challenge,
                    onSigned = { onResult(true) },
                    onFallback = { onResult(false) },
                    onCancel = { onResult(false) },
                )
            } else {
                onResult(false)
            }
        }
        ReleaseAuthMethod.PIN -> onResult(false)
    }
}
