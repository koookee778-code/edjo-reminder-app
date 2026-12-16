package com.edjo.reminder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The face must follow the turn itself: thinking, then done, then quiet. Never a random timer. */
class FaceFlowTest {

    @Test
    fun aMessageInFlightIsThinking() {
        val now = 1_000L
        assertEquals(
            EdjoFaceFlow.Phase.THINKING,
            EdjoFaceFlow.phaseAt(now, sentAt = 900L, repliedAt = 0L, speakMs = 1_000L, audioPlaying = false)
        )
    }

    @Test
    fun theAnswerShowsDoneThenGoesQuiet() {
        val replied = 10_000L
        assertEquals(
            "right after the answer the face shows done",
            EdjoFaceFlow.Phase.DONE,
            EdjoFaceFlow.phaseAt(replied + 10L, sentAt = 9_000L, repliedAt = replied, speakMs = 1_000L, audioPlaying = false)
        )
        assertEquals(
            "and it must not stay there forever",
            EdjoFaceFlow.Phase.IDLE,
            EdjoFaceFlow.phaseAt(replied + EdjoFaceFlow.DONE_MS + 50L, sentAt = 9_000L, repliedAt = replied, speakMs = 1_000L, audioPlaying = false)
        )
    }

    @Test
    fun silenceNeverOpensTheMouth() {
        val replied = 5_000L
        val phase = EdjoFaceFlow.phaseAt(replied + 100L, sentAt = 4_000L, repliedAt = replied, speakMs = 2_000L, audioPlaying = false)
        assertTrue("no audio means no speaking state, got $phase", phase != EdjoFaceFlow.Phase.SPEAKING)
    }

    @Test
    fun realAudioGivesSpeakingThenDone() {
        val replied = 5_000L
        assertEquals(
            EdjoFaceFlow.Phase.SPEAKING,
            EdjoFaceFlow.phaseAt(replied + 500L, sentAt = 4_000L, repliedAt = replied, speakMs = 2_000L, audioPlaying = true)
        )
        assertEquals(
            "after the audio ends it settles into done",
            EdjoFaceFlow.Phase.DONE,
            EdjoFaceFlow.phaseAt(replied + 2_500L, sentAt = 4_000L, repliedAt = replied, speakMs = 2_000L, audioPlaying = true)
        )
    }

    @Test
    fun theSpeakingWindowIsBounded() {
        assertEquals(EdjoFaceFlow.MIN_SPEAK_MS, EdjoFaceFlow.speakMs(0))
        assertEquals(EdjoFaceFlow.MAX_SPEAK_MS, EdjoFaceFlow.speakMs(10_000))
        assertTrue(EdjoFaceFlow.speakMs(40) > EdjoFaceFlow.MIN_SPEAK_MS)
    }

    @Test
    fun aFreshAppWithNoTurnIsIdle() {
        assertEquals(
            EdjoFaceFlow.Phase.IDLE,
            EdjoFaceFlow.phaseAt(1_000L, sentAt = 0L, repliedAt = 0L, speakMs = 1_000L, audioPlaying = false)
        )
    }
}
