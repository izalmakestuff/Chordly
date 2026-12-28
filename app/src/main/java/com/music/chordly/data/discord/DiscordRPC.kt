package com.music.chordly.data.discord

import com.music.chordly.data.model.Song
import com.music.chordly.data.model.artworkAt
import java.net.URI

/** Only the official Android Social SDK adapter may supply this transport. */
internal interface PresenceClient {
    suspend fun publish(title: String, artist: String, art: String, elapsedMs: Long, durationMs: Long,
        speed: Float, buttons: List<Pair<String, String>>)
    suspend fun clear()
    suspend fun release()
}

class DiscordRPC {
    private val client = checkNotNull(provider).invoke()
    suspend fun close() { ListeningRequests.stop(); client.clear() }
    suspend fun closeRPC() { ListeningRequests.stop(); client.release() }

    suspend fun updateSong(
        song: Song,
        currentPlaybackTimeMillis: Long,
        durationMillis: Long,
        playbackSpeed: Float = 1.0f,
        useDetails: Boolean = false,
        status: String = "online",
        button1Text: String = "",
        button1Visible: Boolean = true,
        button2Text: String = "",
        button2Visible: Boolean = true,
        activityType: String = "listening",
        activityName: String = "",
        audioQuality: String? = null,
    ) = runCatching {
        val invite = if (button1Visible) ListeningRequests.start() else {
            ListeningRequests.stop()
            null
        }
        val buttons = buildList {
            if (invite != null) add(buttonLabel(button1Text, DEFAULT_BUTTON_1, song) to invite)
            if (button2Visible) add(buttonLabel(button2Text, DEFAULT_BUTTON_2, song) to PROJECT_URL)
        }
        client.publish(song.title, listOfNotNull(song.artist, audioQuality).joinToString(" · "),
            artwork(song), currentPlaybackTimeMillis, durationMillis, playbackSpeed, buttons)
    }

    companion object {
        internal val ready = kotlinx.coroutines.flow.MutableStateFlow(false)
        @Volatile internal var provider: (() -> PresenceClient)? = null
        val available get() = provider != null
        const val PROJECT_URL = "https://chordly.duckdns.org/"

        const val DEFAULT_BUTTON_1 = "Listen Together"
        const val DEFAULT_BUTTON_2 = "Visit Chordly"

        const val BRAND = "chordly"

        // Never share file paths, signed query strings or non-public artwork hosts.
        internal fun artwork(song: Song): String {
            val url = song.artworkAt(1024) ?: return BRAND
            val uri = runCatching { URI(url) }.getOrNull() ?: return BRAND
            if (uri.scheme != "https" || uri.userInfo != null || uri.port != -1 ||
                uri.rawQuery != null || uri.rawFragment != null || url.length > 256) return BRAND
            return when (uri.host) {
                "lh3.googleusercontent.com", "yt3.googleusercontent.com", "i.ytimg.com", "yt3.ggpht.com" -> url
                else -> BRAND
            }
        }

        /**
         * Resolves template variables in text.
         * Supported: {song_name}, {artist_name}, {album_name}
         */
        fun resolveVariables(text: String, song: Song): String {
            return text
                .replace("{song_name}", song.title)
                .replace("{artist_name}", song.artist)
                .replace("{album_name}", song.albumName ?: "")
        }

        /** Discord drops a whole activity whose button label isn't 1 to 32 characters. */
        const val BUTTON_LABEL_MAX = 32

        /**
         * A button's label with its variables filled in, kept to what Discord
         * accepts: cut to fit with an ellipsis, and [fallback] when it comes
         * out empty (an {album_name} for a single), so a long song name never
         * takes the whole card down (#1258).
         */
        fun buttonLabel(text: String, fallback: String, song: Song): String {
            val label = resolveVariables(text.ifEmpty { fallback }, song).trim()
            if (label.isEmpty()) return fallback
            if (label.codePointCount(0, label.length) <= BUTTON_LABEL_MAX) return label
            // By code point, so an emoji is never cut in half.
            val end = label.offsetByCodePoints(0, BUTTON_LABEL_MAX - 1)
            return label.substring(0, end).trimEnd() + "…"
        }
    }
}
