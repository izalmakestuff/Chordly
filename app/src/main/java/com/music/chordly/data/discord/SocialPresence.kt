package com.music.chordly.data.discord

import androidx.annotation.Keep
import kotlinx.coroutines.*

@Keep
internal class SocialPresence(private val id: Long) : PresenceClient {
    private external fun update(id: Long, title: ByteArray, artist: ByteArray, art: ByteArray, start: Long, end: Long, buttons: Array<ByteArray>)
    private external fun authorize(id: Long)
    private external fun browserChallenge(id: Long): String
    private external fun browserScopes(): String
    private external fun completeBrowser(id: Long, code: ByteArray, redirect: ByteArray)
    private external fun resumeGrant(id: Long, grant: ByteArray)
    private external fun takeRotation(): ByteArray?
    private external fun connection(): Int
    private external fun disconnect()
    private external fun pump(): Int
    private external fun stop()
    private var callbacks: Job? = null
    private var disposed = false

    override suspend fun publish(title: String, artist: String, art: String, elapsedMs: Long, durationMs: Long,
        speed: Float, buttons: List<Pair<String, String>>) = withContext(Dispatchers.Main.immediate) {
        if (disposed) return@withContext
        val now = System.currentTimeMillis()
        val rate = speed.toDouble().takeIf { it.isFinite() && it > 0 } ?: 1.0
        val position = elapsedMs.coerceAtLeast(0L)
        val start = (now - (position / rate).toLong()) / 1000
        val end = if (durationMs > position) (now + ((durationMs - position) / rate).toLong()) / 1000 else 0L
        status.value = 1
        update(id, title.encodeToByteArray(), artist.encodeToByteArray(), art.encodeToByteArray(), start, end,
            buttons.flatMap { listOf(it.first.encodeToByteArray(), it.second.encodeToByteArray()) }.toTypedArray())
        if (callbacks == null) callbacks = CoroutineScope(Dispatchers.Main.immediate).launch {
            while (isActive) {
                status.value = pump()
                delay(100)
            }
        }
    }

    override suspend fun clear() = withContext(Dispatchers.Main.immediate) {
        callbacks?.cancel()
        callbacks = null
        if (!disposed) { stop(); status.value = 0 }
    }

    override suspend fun release() = withContext(Dispatchers.Main.immediate) {
        clear()
        disposed = true
    }

    enum class Callback { Ignore, Direct, Browser }
    enum class Link { Idle, Authorizing, Connected, Failed, Reconnecting }

    companion object {
        val link = kotlinx.coroutines.flow.MutableStateFlow(Link.Idle)
        private var authJob: Job? = null
        private lateinit var store: DiscordSessionStore
        private var bridge: SocialPresence? = null

        val browserUrl = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
        private var pendingBrowser: BrowserRequest? = null
        private var direct = false

        private fun forgetRequest() {
            pendingBrowser = null
            browserUrl.value = null
            direct = false
        }

        fun handleCallback(uri: android.net.Uri): Callback {
            val sdk = bridge ?: return Callback.Ignore
            if (link.value != Link.Authorizing || !BrowserRequest.matchesRedirect(
                    sdk.id, uri.scheme, uri.encodedAuthority, uri.encodedPath, uri.encodedFragment
                )
            ) return Callback.Ignore
            val states = uri.getQueryParameters("state")
            if (direct) {
                if (states.any { it.startsWith("chordly_") }) return Callback.Ignore
                return Callback.Direct
            }
            val request = pendingBrowser ?: return Callback.Ignore
            if (!request.accepts(states.singleOrNull(), android.os.SystemClock.elapsedRealtime())) return Callback.Ignore
            val code = uri.getQueryParameters("code").singleOrNull()
            forgetRequest()
            if (uri.getQueryParameter("error") != null || code.isNullOrBlank() || code.length > 2048) {
                authJob?.cancel()
                sdk.disconnect()
                link.value = Link.Failed
            } else {
                sdk.completeBrowser(sdk.id, code.encodeToByteArray(), BrowserRequest.REDIRECT.encodeToByteArray())
            }
            return Callback.Browser
        }

        fun connect(browser: Boolean = false) {
            val sdk = bridge ?: return
            if (link.value == Link.Connected || link.value == Link.Reconnecting) return
            if (authJob?.isActive == true) {
                if (!browser) return
                authJob?.cancel()
            }
            forgetRequest()
            link.value = Link.Authorizing
            val deadline = android.os.SystemClock.elapsedRealtime() + 180_000L
            if (browser) {
                val request = BrowserRequest(sdk.id, sdk.browserChallenge(sdk.id), sdk.browserScopes(), deadline)
                pendingBrowser = request
                browserUrl.value = request.url
            } else {
                direct = true
                sdk.authorize(sdk.id)
            }
            monitor(sdk, restore = false, deadline)
        }

        private fun monitor(sdk: SocialPresence, restore: Boolean, deadline: Long = 0) {
            authJob = CoroutineScope(Dispatchers.Main.immediate).launch {
                var approved = restore
                var retry = restore
                var waitMs = 2000L
                var expires = deadline
                while (isActive) {
                    if (retry) {
                        // Android Keystore can be briefly unavailable during startup.
                        val grant = withContext(Dispatchers.IO) {
                            var saved = store.read()
                            if (saved == null && store.hasGrant()) {
                                for (pause in listOf(500L, 1500L, 4000L)) {
                                    delay(pause)
                                    saved = store.read()
                                    if (saved != null) break
                                }
                            }
                            saved
                        }
                        if (grant == null) {
                            link.value = if (restore && expires == 0L) Link.Idle else Link.Failed
                            return@launch
                        }
                        try { sdk.resumeGrant(sdk.id, grant) } finally { grant.fill(0) }
                        expires = android.os.SystemClock.elapsedRealtime() + 60_000L
                        retry = false
                    }
                    val state = sdk.connection()
                    sdk.takeRotation()?.let { grant ->
                        val owner = coroutineContext.job
                        withContext(Dispatchers.IO + NonCancellable) {
                            // Persist a rotation before reconnecting. The old grant may
                            // already be revoked. Never resurrect a session after unlink.
                            try {
                                for (attempt in 0..2) {
                                    if (!owner.isActive) break
                                    try {
                                        synchronized(store) {
                                            if (owner.isActive) store.save(grant.copyOf())
                                        }
                                        break
                                    } catch (_: Exception) {
                                        if (attempt == 2) android.util.Log.w("Chordly", "Discord session storage unavailable")
                                        else delay(200L * (attempt + 1))
                                    }
                                }
                            } finally {
                                grant.fill(0)
                            }
                        }
                        ensureActive()
                    }
                    val now = android.os.SystemClock.elapsedRealtime()
                    when {
                        state == 2 -> {
                            link.value = Link.Connected
                            waitMs = 2000L
                            expires = Long.MAX_VALUE
                            if (!approved) {
                                forgetRequest()
                                approved = true
                                com.music.chordly.data.settings.AppSettings.setDiscordRpcEnabled(true)
                            }
                        }
                        state == 5 -> {
                            store.clear()
                            break
                        }
                        state == 3 || now >= expires -> {
                            if (!approved) break
                            link.value = Link.Reconnecting
                            status.value = 0
                            sdk.disconnect()
                            delay(waitMs)
                            waitMs = (waitMs * 2).coerceAtMost(120_000L)
                            retry = true
                            continue
                        }
                        state == 4 -> {
                            if (expires == Long.MAX_VALUE) expires = now + 90_000L
                            link.value = Link.Reconnecting
                        }
                    }
                    delay(if (approved) 250L else 50L)
                }
                forgetRequest()
                sdk.disconnect()
                link.value = Link.Failed
                status.value = 0
            }
        }

        fun unlink() {
            authJob?.cancel()
            authJob = null
            forgetRequest()
            com.music.chordly.data.settings.AppSettings.setDiscordRpcEnabled(false)
            bridge?.disconnect()
            if (::store.isInitialized) store.clear()
            link.value = Link.Idle
            status.value = 0
        }

        val status = kotlinx.coroutines.flow.MutableStateFlow(0)
        fun install(activity: android.app.Activity, id: Long) {
            if (id > 0 && runCatching { bindDiscord(activity) }.getOrElse {
                    android.util.Log.w("Chordly", "Discord SDK unavailable", it)
                    false
                }) {
                if (bridge == null) {
                    store = DiscordSessionStore(activity.applicationContext, id)
                    bridge = SocialPresence(id)
                    link.value = Link.Reconnecting
                    monitor(checkNotNull(bridge), restore = true)
                }
                DiscordRPC.provider = { SocialPresence(id) }
                DiscordRPC.ready.value = true
            }
        }
    }
}
