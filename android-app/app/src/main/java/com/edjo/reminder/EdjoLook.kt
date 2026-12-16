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
     * The packed Lottie face (agent-face, MIT): 94 states, the animations Mido asked for.
     *
     * On since the eye paths inside the pack were rewritten from circles to EMO's squircle: every
     * eye path in all 94 files now has its corners at 0.30 of the eye's side (the ratio measured
     * off LivingAI's own render), so the pack keeps its animation and shows EMO's shape.
     * The drawn screen in [EdjoFaceScreen] stays as the fallback and as the source of the numbers.
     */
    const val USE_LOTTIE_PACK = true

    /**
     * The mouth. Mido's rule: no mouth at all, except in the rare states listed here. Empty the
     * set and the face is eyes only, which is how EMO reads.
     */
    const val SHOW_MOUTH = true

    /** The only states allowed a mouth: long talking, and the two loudest feelings. */
    val MOUTH_STATES: Set<EdjoMood> = setOf(EdjoMood.speaking, EdjoMood.love, EdjoMood.excited)
}
