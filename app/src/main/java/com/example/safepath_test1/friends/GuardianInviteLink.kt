package com.example.safepath_test1.friends

import android.content.Context
import android.content.Intent
import java.net.URI
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val InviteHost = "safepath.site"
private const val InvitePath = "/guardian-invite"
private val inviteCodePattern = Regex("[0-9]{1,19}\\.[0-9]{1,19}\\.[A-Za-z0-9_-]{43}")

internal fun guardianInviteUrl(code: String): String = "https://$InviteHost$InvitePath?code=$code"

internal fun parseGuardianInvite(input: String): String? {
    val value = input.trim()
    if (inviteCodePattern.matches(value)) return value
    val uri = runCatching { URI(value) }.getOrNull() ?: return null
    if (uri.scheme != "https" || uri.host != InviteHost || uri.path != InvitePath ||
        uri.port != -1 || uri.userInfo != null || uri.fragment != null
    ) return null
    val rawQuery = uri.rawQuery ?: return null
    val codeValue = rawQuery.split('&')
        .firstOrNull { it.startsWith("code=") }
        ?.substringAfter("code=")
        ?: return null
    return codeValue.takeIf { inviteCodePattern.matches(it) }
}

internal object GuardianInviteLink {
    private const val Store = "pending_guardian_invite"
    private const val Key = "code"
    private val pending = MutableStateFlow<String?>(null)
    val code = pending.asStateFlow()

    fun restore(context: Context) {
        pending.value = context.getSharedPreferences(Store, Context.MODE_PRIVATE).getString(Key, null)
            ?.takeIf { inviteCodePattern.matches(it) }
    }

    fun receive(context: Context, intent: Intent?) {
        val link = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.dataString ?: return
        parseGuardianInvite(link)?.let {
            context.getSharedPreferences(Store, Context.MODE_PRIVATE).edit().putString(Key, it).apply()
            pending.value = it
            intent.data = null
        }
    }

    fun consume(context: Context, code: String) {
        if (pending.compareAndSet(code, null)) {
            context.getSharedPreferences(Store, Context.MODE_PRIVATE).edit().remove(Key).apply()
        }
    }

    fun clear(context: Context) {
        pending.value = null
        context.getSharedPreferences(Store, Context.MODE_PRIVATE).edit().remove(Key).apply()
    }
}
