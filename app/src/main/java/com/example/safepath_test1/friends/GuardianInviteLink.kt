package com.example.safepath_test1.friends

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
    return uri.rawQuery?.removePrefix("code=")?.takeIf { inviteCodePattern.matches(it) }
}

internal object GuardianInviteLink {
    private val pending = MutableStateFlow<String?>(null)
    val code = pending.asStateFlow()

    fun receive(intent: Intent?) {
        val link = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.dataString ?: return
        if (!link.startsWith("https://$InviteHost$InvitePath?code=")) return
        parseGuardianInvite(link)?.let { pending.value = it }
    }

    fun consume(code: String) {
        pending.compareAndSet(code, null)
    }
}
