package com.edjo.reminder

/**
 * Which character Edjo shows on screen.
 *
 * Mido's call (Dec 16): the drawn 2D robot is what the user sees, in the chat and in the call.
 * The 3D head stays in the code, built and working, but nothing switches it on: no build flag,
 * no device check, no fallback. Turning it on is a decision for Mido, and then this constant is
 * the one line that changes.
 */
object EdjoLook {
    /** The 3D head. Off by default; the 2D robot is the character users see. */
    const val USE_3D_HEAD = false

    /**
     * The packed Lottie face (agent-face, MIT). Off since Dec 16: Mido looked at it and said the
     * eyes read as big circles, not EMO's eyes. The drawn screen in [EdjoFaceScreen] is what the
     * app shows now, because its eye geometry is the measured one and every state comes from
     * [EdjoFaceSpec]. The pack and its 94 states stay in assets/face, unused, behind this flag.
     */
    const val USE_LOTTIE_PACK = false

    /**
     * The mouth. Mido's rule from the start: no mouth at all. It is drawn only when this is
     * true, so one line turns it back on if he wants a speaking mouth after all. Off = the eyes
     * carry everything, which is how EMO reads.
     */
    const val SHOW_MOUTH = false
}
