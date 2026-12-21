package com.music.chordly

import com.music.chordly.data.discord.BrowserRequest
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

class DiscordBrowserRequestTest {
    @Test fun authorizationIsBoundToOneAttemptAndHasAnExpiry() {
        val scopes = "openid sdk.social_layer_presence"
        val request = BrowserRequest(123L, "sample_challenge", scopes, 1000)
        val url = request.url.toHttpUrl()
        assertEquals("https", url.scheme)
        assertEquals("discord.com", url.host)
        assertEquals("/oauth2/authorize", url.encodedPath)
        assertEquals("https://chordly.duckdns.org/discord/callback", url.queryParameter("redirect_uri"))
        assertEquals(scopes, url.queryParameter("scope"))
        assertEquals("S256", url.queryParameter("code_challenge_method"))
        assertEquals("sample_challenge", url.queryParameter("code_challenge"))
        assertNull(url.queryParameter("code_verifier"))
        val state = url.queryParameter("state")
        assertTrue(request.accepts(state, 999))
        assertFalse(request.accepts(state, 1000))
        assertFalse(request.accepts(null, 500))
        assertFalse(BrowserRequest(123L, "another", scopes, 1000).accepts(state, 500))
    }

    @Test fun callbackAcceptsBrowserAnchorsOnlyOnTheRegisteredRedirect() {
        fun accepts(fragment: String?, scheme: String = "discord-123", authority: String? = null,
                    path: String = "/authorize/callback") =
            BrowserRequest.matchesRedirect(123L, scheme, authority, path, fragment)
        for (anchor in listOf(null, "", "_")) assertTrue(accepts(anchor))
        assertFalse(accepts("code=unexpected"))
        assertFalse(accepts(null, scheme = "discord-999"))
        assertFalse(accepts(null, authority = "example.org"))
        assertFalse(accepts("_", path = "/authorize"))
    }
}
