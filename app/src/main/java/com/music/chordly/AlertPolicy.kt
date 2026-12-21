package com.music.chordly

internal object AlertPolicy {
    fun release(previous: Set<String>?, current: List<String>): String? =
        if (previous.isNullOrEmpty()) null else current.firstOrNull { it !in previous }

    fun candidate(ids: List<String>, history: Set<String>, shown: Set<String>) =
        ids.firstOrNull { it !in history && "pick:$it" !in shown && it.matches(Regex("[a-zA-Z0-9_-]{11}")) }
}
