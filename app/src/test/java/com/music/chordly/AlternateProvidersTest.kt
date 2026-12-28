package com.music.chordly

import com.music.chordly.data.lyrics.LyricsSource
import com.music.chordly.ui.alternateProviders
import org.junit.Assert.assertEquals
import org.junit.Test

class AlternateProvidersTest {
    private val order = LyricsSource.offered.take(4)
    private val enabled = order.toSet()

    @Test fun rotatesFromTheCurrentProvider() {
        assertEquals(listOf(order[2], order[3], order[0]), alternateProviders(order, enabled, order[1]))
    }
    @Test fun ignoresDisabledHiddenAndDuplicateEntries() {
        val hidden = LyricsSource.entries.first { it.hidden }
        assertEquals(listOf(order[3]), alternateProviders(order + hidden + order, setOf(order[3], hidden), order[0]))
    }
    @Test fun embeddedWordsStartWithPreferredSource() {
        assertEquals(order, alternateProviders(order, enabled, null))
    }
    @Test fun neverRetriesTheCurrentSource() {
        assertEquals(emptyList<LyricsSource>(), alternateProviders(order, setOf(order[2]), order[2]))
    }
}
