package com.music.chordly.data.discord

import android.app.*
import android.content.*
import android.os.SystemClock
import android.widget.Toast
import com.music.chordly.R
import com.music.chordly.data.listentogether.ListenTogether
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/** A public presence URL identifies the session. Its private capability stays in memory. */
internal object ListeningRequests {
    private const val ORIGIN = "https://chordly.duckdns.org"
    private const val CHANNEL = "join-requests"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var app: Context
    private val manager get() = app.getSystemService(NotificationManager::class.java)!!
    private class Session(val key: String, val id: String) {
        val pending = ConcurrentHashMap<String, Long>()
        var job: Job? = null
    }
    @Volatile private var session: Session? = null
    fun install(context: Context) { app = context.applicationContext }
    fun currentUrl(): String? = session?.let { "$ORIGIN/listen/${it.id}" }
    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    @Synchronized fun start(): String? {
        if (!::app.isInitialized || !manager.areNotificationsEnabled()) return null
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Listen Together requests", NotificationManager.IMPORTANCE_HIGH))
        if (manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return null
        currentUrl()?.let { return it }
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }.hex()
        val live = Session(key, MessageDigest.getInstance("SHA-256").digest(key.encodeToByteArray()).hex())
        session = live
        live.job = scope.launch {
            while (isActive && session === live) {
                try {
                    val response = post(live, "poll")
                    ensureActive()
                    val items = response.getJSONArray("requests")
                    val active = mutableSetOf<String>()
                    for (i in 0 until items.length()) {
                        val g = items.getJSONObject(i)
                        val id = g.getString("id")
                        active.add(id)
                        val ttl = (g.getLong("until") - response.getLong("now")).coerceAtMost(120000L)
                        if (ttl > 0 && live.pending.putIfAbsent(id, SystemClock.elapsedRealtime() + ttl) == null) {
                            notifyGuest(live, id, g.getString("name"), ttl)
                        }
                    }
                    for (id in live.pending.keys) if (id !in active) {
                        live.pending.remove(id)
                        manager.cancel(id, 2)
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { delay(4000) }
                delay(5000)
            }
        }
        return currentUrl()
    }

    @Synchronized fun stop() {
        val old = session ?: return
        session = null
        old.job?.cancel()
        old.pending.keys.forEach { manager.cancel(it, 2) }
        scope.launch { runCatching { post(old, "stop") } }
    }

    private fun post(s: Session, route: String, payload: JSONObject = JSONObject()): JSONObject {
        val c = URL("$ORIGIN/api/v1/listen/${s.id}/$route").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 4000
            c.readTimeout = 5000
            c.instanceFollowRedirects = false
            c.requestMethod = "POST"
            c.setRequestProperty("Authorization", "Bearer ${s.key}")
            c.setRequestProperty("Content-Type", "application/json")
            c.doOutput = true
            c.outputStream.use { it.write(payload.toString().encodeToByteArray()) }
            check(c.responseCode == 200)
            return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        } finally { c.disconnect() }
    }

    @Synchronized private fun notifyGuest(s: Session, id: String, name: String, ttl: Long) {
        if (session !== s) return
        fun action(label: String, allow: Boolean): Notification.Action {
            val intent = Intent(app, JoinDecisionReceiver::class.java).apply {
                this.action = "com.music.chordly.join.$id.$allow"
                putExtra("request", id)
                putExtra("allow", allow)
            }
            val pi = PendingIntent.getBroadcast(app, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT)
            return Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(app, R.drawable.ic_notification_logo),label,pi)
                .apply { if (android.os.Build.VERSION.SDK_INT >= 31) setAuthenticationRequired(true) }.build()
        }
        val note = Notification.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification_logo)
            .setContentTitle("$name wants to join listening with you")
            .setContentText("Guest name is self-reported. Allow shares a room invite.")
            .setStyle(Notification.BigTextStyle().bigText("$name wants to join listening with you. This name is self-reported. Allow shares a room invite."))
            .setVisibility(Notification.VISIBILITY_PRIVATE).setTimeoutAfter(ttl)
            .addAction(action("Allow", true)).addAction(action("Decline", false)).build()
        try { manager.notify(id, 2, note) } catch (_: SecurityException) { s.pending.remove(id) }
    }

    fun answer(id: String, allow: Boolean, finish: () -> Unit) {
        scope.launch {
            try {
                val live = session ?: return@launch
                val expires = live.pending.remove(id) ?: return@launch
                manager.cancel(id, 2)
                if (SystemClock.elapsedRealtime() >= expires) return@launch
                val data = JSONObject().put("id", id).put("decision", if (allow) "allow" else "decline")
                if (allow) {
                    val (code, hostToken) = withContext(Dispatchers.Main) {
                        check(session === live)
                        ListenTogether.roomForDiscord(ORIGIN)
                    }
                    data.put("code", code).put("hostToken", hostToken)
                }
                check(live === session && SystemClock.elapsedRealtime() < expires)
                post(live, "decision", data)
            } catch (_: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(app, "Request expired or room unavailable. Check your connection and host settings.", Toast.LENGTH_LONG).show()
                }
            } finally { finish() }
        }
    }
}

class JoinDecisionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("request") ?: return
        val result = goAsync()
        ListeningRequests.answer(id, intent.getBooleanExtra("allow", false)) { result.finish() }
    }
}
