package com.edjo.reminder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The local filler is a decision, so the decision is what gets tested — no phone needed. */
class FillerTest {

    @Test
    fun nothingIsSaidBeforeSixHundredMilliseconds() {
        assertFalse(EdjoFiller.shouldSpeak(0, serverAudioStarted = false, localSpoken = false))
        assertFalse(EdjoFiller.shouldSpeak(599, serverAudioStarted = false, localSpoken = false))
        assertTrue(EdjoFiller.shouldSpeak(600, serverAudioStarted = false, localSpoken = false))
    }

    @Test
    fun theServersOwnFillerAlwaysWins() {
        assertFalse(
            "the server already made a sound, so the local line must stay quiet",
            EdjoFiller.shouldSpeak(5_000, serverAudioStarted = true, localSpoken = false)
        )
    }

    @Test
    fun oneLocalLinePerTurn() {
        assertFalse(EdjoFiller.shouldSpeak(9_000, serverAudioStarted = false, localSpoken = true))
    }

    @Test
    fun theLineIsShortAndEgyptian() {
        val line = EdjoFiller.pick(3)
        assertTrue("a filler must be a few words, got: $line", line.length in 6..24)
        assertEquals("the pick must be stable for a turn", line, EdjoFiller.pick(3))
        assertEquals("and it must stay inside the list", EdjoFiller.pick(5), EdjoFiller.pick(0))
    }
}
