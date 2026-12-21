package com.music.chordly

import org.junit.Assert.*
import org.junit.Test

class HistoryEnvelopeTest {
    @Test fun roundTripAndIsolation() {
        val key = HistoryEnvelope.createCode()
        val box = HistoryEnvelope(key)
        val plain = "music 🎶".encodeToByteArray()
        assertEquals(86, key.length)
        assertEquals(43, box.handle.length)
        val sealed = box.seal(plain)
        assertFalse(box.seal(plain).contentEquals(sealed))
        assertArrayEquals(plain, HistoryEnvelope(key).open(sealed))
        assertTrue(runCatching { HistoryEnvelope(HistoryEnvelope.createCode()).open(sealed) }.isFailure)
        sealed[13] = sealed[13].inc()
        assertTrue(runCatching { box.open(sealed) }.isFailure)
        assertTrue(runCatching { box.seal(ByteArray(32740)) }.isFailure)
    }
}
