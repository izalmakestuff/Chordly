package com.music.chordly

import com.music.chordly.data.discord.DiscordRPC
import org.junit.Assert.*
import org.junit.Test
import com.music.chordly.data.model.Song

class DiscordPresenceTest {
    @Test fun previewRequiresNoCredentials() {
        assertFalse(DiscordRPC.available)
        assertEquals("Visit Chordly", DiscordRPC.DEFAULT_BUTTON_2)
        assertEquals("https://chordly.duckdns.org/", DiscordRPC.PROJECT_URL)
    }

    @Test fun artworkSelection() {
        fun art(url: String?) = DiscordRPC.artwork(Song("abcdefghijk", "Track", "Artist", url))
        assertEquals("chordly", art(null))
        assertEquals("chordly", art("file:///local/art.jpg"))
        assertEquals("chordly", art("https://i.ytimg.com.invalid/cover"))
        assertEquals("chordly", art("https://i.ytimg.com/cover?query=private"))
        assertEquals("https://lh3.googleusercontent.com/cover", art("https://lh3.googleusercontent.com/cover"))
    }
}
