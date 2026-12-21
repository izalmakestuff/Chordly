package com.music.chordly.data.lyrics

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlin.math.abs
import okhttp3.HttpUrl.Companion.toHttpUrl

/** Chordly gateway. Keep the original enum and class names for saved preferences. */
object ChordlyLyrics {
    private const val BASE = "https://chordly.duckdns.org/api"
    private val video = Regex("[A-Za-z0-9_-]{11}")

    suspend fun lyrics(videoId: String, durationMs: Long, title: String = "", artist: String = ""): List<LyricLine>? =
        withContext(Dispatchers.IO) {
            if (!video.matches(videoId)) return@withContext null
            val seconds = durationMs / 1000
            val url = if (seconds in 1L..14400L && title.isNotBlank() && artist.isNotBlank()) {
                "$BASE/v2/lyrics".toHttpUrl().newBuilder()
                    .addQueryParameter("videoId", videoId)
                    .addQueryParameter("title", title)
                    .addQueryParameter("artist", artist)
                    .addQueryParameter("duration", seconds.toString())
                    .build().toString()
            } else "$BASE/v1/lyrics/$videoId"
            lyricsGet(url)?.let { parse(it, seconds) }
        }

    fun parse(body: String, seconds: Long): List<LyricLine>? {
        val response = runCatching { lyricsJson.decodeFromString<Response>(body) }.getOrNull() ?: return null
        if (!response.success) return null
        val track = response.data.orEmpty()
            .filter { seconds <= 0 || abs((it.duration ?: 0).toLong() - seconds) <= 3 }
            .minByOrNull { abs((it.duration ?: 0).toLong() - seconds) } ?: return null

        val lines = track.lines.orEmpty().mapNotNull { line ->
            if (line.text.isBlank() || line.startMs < 0 || line.endMs <= line.startMs) return@mapNotNull null
            val words = line.words.orEmpty().takeIf { parts ->
                parts.all { it.startMs >= line.startMs && it.endMs > it.startMs && it.endMs <= line.endMs && it.text.isNotBlank() }
            }.orEmpty().map { LyricWord(it.startMs, it.endMs, it.text.trim()) }
            LyricLine(line.startMs, line.text.trim(), words, sungUntilMs = line.endMs)
        }
        if (lines.any { it.isWordSynced }) return lines
        return track.richSyncLyrics?.let { EnhancedLrc.parse(it) }?.takeIf { it.isNotEmpty() }
            ?: track.syncedLyrics?.let { LrcLib.parseLrc(it) }?.takeIf { it.isNotEmpty() }
            ?: track.plainLyrics?.lineSequence()?.filter { it.isNotBlank() }
                ?.map { LyricLine(0L, it.trim()) }?.toList()?.takeIf { it.isNotEmpty() }
    }

    @Serializable
    data class Word(val text: String, val startMs: Long, val endMs: Long)

    @Serializable
    data class Line(val text: String, val startMs: Long, val endMs: Long, val words: List<Word>? = null)

    @Serializable
    data class Response(
        val success: Boolean = false,
        val data: List<Track>? = null,
    )

    @Serializable
    data class Track(
        val duration: Int? = null,
        val lines: List<Line>? = null,
        val richSyncLyrics: String? = null,
        val syncedLyrics: String? = null,
        val plainLyrics: String? = null,
    )
}
