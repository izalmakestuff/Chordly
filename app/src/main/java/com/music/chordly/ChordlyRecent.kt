package com.music.chordly

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.music.chordly.auth.EncryptedPrefs
import com.music.chordly.data.model.ShelfItem
import com.music.chordly.data.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private val videoIdPattern = Regex("[A-Za-z0-9_-]{11}")

@Composable
internal fun rememberChordlyRecents(
    song: Song?, playing: Boolean, account: String?, profile: String?, hidden: Boolean,
): List<ShelfItem> {
    if (hidden || account.isNullOrBlank()) return emptyList()
    val context = LocalContext.current.applicationContext
    val key = remember(account, profile) { historyKey(account, profile) }
    val prefs by produceState<android.content.SharedPreferences?>(null, context) {
        value = withContext(Dispatchers.IO) { EncryptedPrefs.openSecure(context, "chordly_recent") }
    }
    var items by remember(key) { mutableStateOf(emptyList<ShelfItem>()) }
    LaunchedEffect(historyRevision, key, prefs, song?.videoId, playing) {
        val store = prefs ?: return@LaunchedEffect
        items = withContext(Dispatchers.IO) {
            runCatching {
                val rows = JSONArray(store.getString(key, "[]") ?: "[]")
                List(rows.length().coerceAtMost(24)) { i ->
                    val row = rows.getJSONObject(i)
                    ShelfItem(row.getString("title"), row.getString("artist"),
                        row.optString("art").takeIf { it.isNotEmpty() },
                        row.getString("id"), null, row.optBoolean("video"))
                }
            }.getOrDefault(emptyList())
        }
        if (!playing || song == null || !videoIdPattern.matches(song.videoId)) return@LaunchedEffect
        delay(2500)
        val track = ShelfItem(song.title, song.artist, song.thumbnailUrl, song.videoId, null, song.isVideo)
        val updated = (listOf(track) + items.filterNot { it.videoId == track.videoId }).take(24)
        if (updated == items) return@LaunchedEffect
        items = updated
        withContext(Dispatchers.IO) {
            val rows = JSONArray()
            updated.forEach {
                rows.put(JSONObject().put("title", it.title).put("artist", it.subtitle)
                    .put("art", it.thumbnailUrl).put("id", it.videoId).put("video", it.isVideo))
            }
            store.edit().putString(key, rows.toString()).apply()
        }
    }
    return items
}
