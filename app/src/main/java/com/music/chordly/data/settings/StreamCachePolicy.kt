package com.music.chordly.data.settings

/** Only transient playback and artwork. Explicit downloads have their own storage. */
internal object StreamCachePolicy {
    const val MIB = 1024L * 1024
    const val AUDIO = 96 * MIB
    const val COVERS = 32 * MIB
    const val CANVAS = 24 * MIB
    const val MIN_AUDIO = 32 * MIB
    const val MAX_AUDIO = 10240 * MIB
    val stops = listOf(32, 64, 96, 128, 192, 256) + (512..10240 step 512) + 10752

    fun limit(bytes: Long): Long =
        if (bytes > MAX_AUDIO) Long.MAX_VALUE else bytes.coerceAtLeast(MIN_AUDIO)

    fun index(bytes: Long): Int = when {
        bytes > MAX_AUDIO -> stops.lastIndex
        else -> stops.indexOfFirst { it * MIB >= bytes }
    }
}
