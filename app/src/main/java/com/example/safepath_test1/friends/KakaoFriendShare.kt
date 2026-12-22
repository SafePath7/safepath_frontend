package com.example.safepath_test1.friends

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent

/** 카카오톡 수신자 선택 화면을 우선 열고, 미설치 시 시스템 공유 시트로 폴백한다. */
fun shareFriendInvite(context: Context, inviteCode: String): String? {
    val message =
        "SafePath 친구 초대예요. 수락하면 서로 친구가 되어 각자의 귀가를 볼 수 있어요.\n${guardianInviteUrl(inviteCode)}"
    val baseIntent =
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, message)
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    val kakaoIntent = Intent(baseIntent).setPackage("com.kakao.talk")
    return try {
        context.startActivity(kakaoIntent)
        null
    } catch (_: ActivityNotFoundException) {
        try {
            val chooser = Intent.createChooser(baseIntent, "친구 초대 링크 공유").apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            null
        } catch (_: Exception) {
            "초대 링크를 공유할 앱을 찾지 못했어요."
        }
    } catch (_: SecurityException) {
        "공유 화면을 열지 못했어요. 앱 상태를 확인하고 다시 시도해 주세요."
    }
}
