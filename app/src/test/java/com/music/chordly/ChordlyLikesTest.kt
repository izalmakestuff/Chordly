package com.music.chordly

import com.music.chordly.data.OfflinePlaylists
import com.music.chordly.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ChordlyLikesTest {
    private val online = Song("Pu4T3y70000", "Track", "Artist", null)

    @Test fun streamedAndDownloadedVersionsShareTheGuestHeart() {
        assertEquals(OfflinePlaylists.likeKey(online),
            OfflinePlaylists.likeKey(online.copy(localUri = "file:///storage/music/copy.m4a")))
    }

    @Test fun differentSongsWithMatchingTitlesRemainDistinct() {
        assertNotEquals(OfflinePlaylists.likeKey(online),
            OfflinePlaylists.likeKey(online.copy(videoId = "Pu4T3y70001")))
    }

    @Test fun deviceLikesKeepTheirExistingUriKeys() {
        val uri = "content://media/external/audio/media/42"
        assertEquals(uri, OfflinePlaylists.likeKey(online.copy(videoId = uri, localUri = uri)))
    }
}
