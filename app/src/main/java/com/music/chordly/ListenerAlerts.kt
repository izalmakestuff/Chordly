package com.music.chordly

import android.app.*
import android.content.*
import android.net.Uri
import androidx.work.*
import com.music.chordly.data.AppUpdateChecker
import com.music.chordly.data.YtMusicRepository
import java.net.URL
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

internal object ListenerAlerts {
    val open = MutableStateFlow(false)
    val kinds = mapOf("news" to "From Chordly", "update" to "App updates",
        "pick" to "Daily music pick", "artist" to "Followed artists")
    private const val action = "com.music.chordly.INBOX"
    private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    fun account() = ChordlyApplication.authStore.activeSession?.let { "${it.accountId}:${it.activeProfileId}" }
    fun prefs(c: Context) = c.getSharedPreferences("listener-alerts", Context.MODE_PRIVATE)
    fun store(c: Context) = c.getSharedPreferences("inbox-" + Uri.encode(account() ?: "local"), Context.MODE_PRIVATE)
    fun consume(intent: Intent?) {
        if (intent?.action == action) {
            intent.action = null
            open.value = true
        }
    }
    fun schedule(c: Context, now: Boolean = false) {
        val wm = WorkManager.getInstance(c)
        if (kinds.keys.none { prefs(c).getBoolean(it, false) }) {
            wm.cancelUniqueWork("listener-checks")
            wm.cancelUniqueWork("listener-now")
            return
        }
        wm.enqueueUniquePeriodicWork("listener-checks", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ListenerWorker>(30, TimeUnit.MINUTES)
                .setConstraints(network).build())
        if (now) wm.enqueueUniqueWork("listener-now", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<ListenerWorker>().setConstraints(network).build())
    }
    fun intent(c: Context, path: String): Intent {
        val i = Intent(c, MainActivity::class.java)
        if (path.startsWith("watch?v=") || path.startsWith("browse/")) {
            i.setAction(Intent.ACTION_VIEW).data = Uri.parse("https://music.youtube.com/$path")
        } else i.action = action
        return i
    }
}

class ListenerWorker(c: Context, params: WorkerParameters) : CoroutineWorker(c, params) {
    private companion object { val lock = Mutex() }
    private val ctx = applicationContext
    private val prefs = ListenerAlerts.prefs(ctx)
    private val who = ListenerAlerts.account()
    private val db = ListenerAlerts.store(ctx)
    private fun enabled(kind: String) = who == ListenerAlerts.account() && prefs.getBoolean(kind, false) && !isStopped
    private fun seen() = db.getString("seen", "")!!.split(',').filter(String::isNotBlank)
    private fun send(kind: String, id: String, title: String, body: String, path: String = "") {
        val key = "$kind:$id"
        if (!enabled(kind) || key in seen()) return
        val list = JSONArray(db.getString("items", "[]"))
        while (list.length() >= 30) list.remove(0)
        list.put(JSONObject().put("title", title).put("body", body).put("path", path).put("kind", kind))
        db.edit().putString("items", list.toString())
            .putString("seen", (seen() + key).takeLast(256).joinToString(",")).apply()
        val manager = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (!manager.areNotificationsEnabled()) return
        val channel = "listener-$kind"
        manager.createNotificationChannel(NotificationChannel(channel, ListenerAlerts.kinds.getValue(kind),
            NotificationManager.IMPORTANCE_DEFAULT))
        val tap = PendingIntent.getActivity(ctx, key.hashCode(), ListenerAlerts.intent(ctx, path),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notice = Notification.Builder(ctx, channel).setSmallIcon(R.drawable.ic_notification_logo)
            .setContentTitle(title).setContentText(body).setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(tap).setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).build()
        try { manager.notify(channel, 1, notice) } catch (_: SecurityException) { /* Permission changed. */ }
    }
    private suspend fun check(kind: String, minutes: Long, block: suspend () -> Unit) {
        val now = System.currentTimeMillis()
        if (!enabled(kind) || now - db.getLong("last:$kind", 0) in 0 until minutes * 60000L) return
        try {
            block()
            if (enabled(kind)) db.edit().putLong("last:$kind", now).apply()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { /* Retry this source on the next scheduled run. */ }
    }
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        lock.withLock {
            check("news", 10) {
                val conn = URL("https://chordly.duckdns.org/api/v1/announcements").openConnection()
                conn.connectTimeout = 6000
                conn.readTimeout = 8000
                val posts = JSONArray(conn.getInputStream().bufferedReader().use { it.readText() })
                for (i in 0 until posts.length()) {
                    val post = posts.getJSONObject(i)
                    send("news", post.getString("id"), post.getString("title"), post.getString("body"))
                }
            }
            check("update", 180) {
                if (AppUpdateChecker.check() == AppUpdateChecker.CheckResult.AVAILABLE) {
                    AppUpdateChecker.available.value?.let {
                        send("update", it.version, "Chordly ${it.version} is available", "Open Chordly to review the update.")
                    }
                }
            }
            if (who != null) {
                check("pick", 1440) {
                    val history = YtMusicRepository.recentHistory().getOrThrow()
                    val seed = history.take(10).groupBy { it.artistId ?: it.artist }
                        .maxByOrNull { it.value.size }?.value?.first() ?: error("No history")
                    val songs = YtMusicRepository.radio(seed.videoId).getOrThrow().filterNot { it.isVideo }
                    val id = AlertPolicy.candidate(songs.map { it.videoId }, history.map { it.videoId }.toSet(),
                        seen().toSet()) ?: return@check
                    val track = songs.first { it.videoId == id }
                    send("pick", id, "Because you played ${seed.artist}", "${track.title} · ${track.artist}", "watch?v=$id")
                }
                check("artist", 180) {
                    val artists = YtMusicRepository.followedArtists().getOrThrow()
                        .filter { it.browseId?.startsWith("UC") == true }.distinctBy { it.browseId }
                    if (artists.isEmpty()) return@check
                    var pos = db.getInt("cursor", 0) % artists.size
                    for (step in 0 until minOf(6, artists.size)) {
                        if (!enabled("artist")) break
                        val artist = artists[pos]
                        pos = (pos + 1) % artists.size
                        db.edit().putInt("cursor", pos).apply()
                        val channel = artist.browseId!!
                        val page = YtMusicRepository.artistLanding(channel).getOrNull() ?: continue
                        if (page.subscription?.subscribed == false || !enabled("artist")) continue
                        val releases = page.sections.flatMap { it.items }.filter { it.browseId?.startsWith("MPRE") == true }
                        if (releases.isEmpty()) continue
                        val ids = releases.map { it.browseId!! }.distinct()
                        val prev = db.getStringSet(channel, null)
                        val fresh = AlertPolicy.release(prev, ids)
                        db.edit().putStringSet(channel, (ids + prev.orEmpty()).distinct().take(120).toSet()).apply()
                        if (fresh != null && "artist:$fresh" !in seen()) {
                            send("artist", fresh, "New from ${artist.title}", releases.first { it.browseId == fresh }.title,
                                "browse/$fresh")
                            break
                        }
                    }
                }
            }
            Result.success()
        }
    }
}
