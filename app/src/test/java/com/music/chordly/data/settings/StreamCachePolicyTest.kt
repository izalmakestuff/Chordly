package com.music.chordly.data.settings

import org.junit.Assert.*
import org.junit.Test

class StreamCachePolicyTest {
    private val cache = StreamCachePolicy
    @Test fun defaultsAreBounded() {
        assertEquals(152 * cache.MIB, cache.AUDIO + cache.CANVAS + cache.COVERS)
        assertEquals(32 * cache.MIB, cache.limit(0))
    }

    @Test fun sliderRoundTripsIncludingOldLimits() {
        for ((index, mb) in cache.stops.withIndex()) {
            val value = cache.limit(mb * cache.MIB)
            assertEquals(index, cache.index(value))
            if (index == cache.stops.lastIndex) assertEquals(Long.MAX_VALUE, value)
            else assertEquals(mb * cache.MIB, value)
        }
        assertEquals(Long.MAX_VALUE, cache.limit(Long.MAX_VALUE))
        assertTrue((512..10240 step 512).all { it in cache.stops })
    }
}
