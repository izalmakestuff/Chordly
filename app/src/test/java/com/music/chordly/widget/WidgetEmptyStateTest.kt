package com.music.chordly.widget

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class WidgetEmptyStateTest {
    @Test
    fun playAndPauseAreExplicitCommands() {
        org.junit.Assert.assertEquals(com.music.chordly.R.drawable.ic_widget_play, MediaWidgetActions.transportIcon(false))
        org.junit.Assert.assertEquals(com.music.chordly.R.drawable.ic_widget_pause, MediaWidgetActions.transportIcon(true))
        org.junit.Assert.assertEquals(MediaWidgetActions.ACTION_PLAY, MediaWidgetActions.transportAction(false))
        org.junit.Assert.assertEquals(MediaWidgetActions.ACTION_PAUSE, MediaWidgetActions.transportAction(true))
    }


    @Test
    fun `empty snapshot hides the track and disables transport`() {
        val empty = MediaWidgetSnapshot.EMPTY
        assertFalse(empty.hasTrack)
        assertNull(empty.mediaId)
        assertFalse(empty.isPlaying)
        assertFalse(empty.hasPrevious)
        assertFalse(empty.hasNext)
        assertFalse(empty.isLiked)
        assertFalse(empty.canLike)
    }
}
