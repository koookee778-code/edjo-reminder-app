package com.edjo.reminder

/**
 * The order Edjo's face goes through one turn: he thinks while the message is on its way, he talks
 * while the reply is actually being read aloud, he shows "done" for a moment, then he goes quiet.
 *
 * The times are plain numbers and [phaseAt] is a pure function of the clock, so a test can check
 * the whole sequence without a phone. Speaking is only ever entered when audio is really playing:
 * a silent chat shows thinking then done, never a mouth moving with nothing behind it.
 */
object EdjoFaceFlow {

    /** how long the face holds "done" before going quiet again */
    const val DONE_MS = 1_600L

    /** reading a reply aloud: long enough to notice, short enough not to linger */
    const val MIN_SPEAK_MS = 1_000L
    const val MAX_SPEAK_MS = 4_000L
    const val PER_CHAR_MS = 55L

    enum class Phase { IDLE, THINKING, SPEAKING, DONE }

    fun speakMs(chars: Int): Long =
        (chars.coerceAtLeast(0) * PER_CHAR_MS).coerceIn(MIN_SPEAK_MS, MAX_SPEAK_MS)

    /**
     * @param sentAt when the user's message left, 0 if nothing was sent this session
     * @param repliedAt when Edjo's answer landed, 0 if there is none yet
     * @param speakMs the window this reply would take to read aloud
     * @param audioPlaying true only while sound is actually coming out of the phone
     */
    fun phaseAt(
        now: Long,
        sentAt: Long,
        repliedAt: Long,
        speakMs: Long,
        audioPlaying: Boolean
    ): Phase {
        if (sentAt > 0L && repliedAt < sentAt) return Phase.THINKING
        if (repliedAt <= 0L) return Phase.IDLE
        val age = now - repliedAt
        if (age < 0L) return Phase.THINKING
        if (audioPlaying && age < speakMs) return Phase.SPEAKING
        val quietFrom = if (audioPlaying) speakMs else 0L
        if (age < quietFrom + DONE_MS) return Phase.DONE
        return Phase.IDLE
    }
}
