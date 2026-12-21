package com.music.chordly.data.discord

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.util.UUID

/** Short-lived public authorization URL. The verifier stays inside the SDK bridge. */
internal class BrowserRequest(id: Long, challenge: String, scopes: String, private val deadline: Long) {
    private val state = "chordly_" + UUID.randomUUID()
    val url: String = "https://discord.com/oauth2/authorize".toHttpUrl().newBuilder()
        .addQueryParameter("client_id", id.toString())
        .addQueryParameter("response_type", "code")
        .addQueryParameter("redirect_uri", REDIRECT)
        .addQueryParameter("scope", scopes)
        .addQueryParameter("state", state)
        .addQueryParameter("code_challenge", challenge)
        .addQueryParameter("code_challenge_method", "S256")
        .build().toString()

    companion object {
        const val REDIRECT = "https://chordly.duckdns.org/discord/callback"
        // Authorization data must come from the query. Only inert anchors are allowed.
        fun matchesRedirect(id: Long, scheme: String?, authority: String?, path: String?, fragment: String?) =
            scheme == "discord-$id" && authority == null && path == "/authorize/callback" &&
                (fragment.isNullOrEmpty() || fragment == "_")
    }

    fun accepts(returned: String?, now: Long) = now < deadline && returned == state
}

/** Both login options share the registered redirect. Only direct SDK flows forward to its activity. */
class DiscordCallbackActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            val uri = intent.data ?: return
            if (intent.action != Intent.ACTION_VIEW || !uri.isHierarchical) return
            when (SocialPresence.handleCallback(uri)) {
                SocialPresence.Callback.Ignore -> return
                SocialPresence.Callback.Direct -> startActivity(Intent(Intent.ACTION_VIEW, uri)
                    .setClassName(this, "com.discord.socialsdk.AuthenticationActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP))
                SocialPresence.Callback.Browser ->
                    startActivity(Intent(this, com.music.chordly.MainActivity::class.java))
            }
        } finally {
            finish()
        }
    }
}
