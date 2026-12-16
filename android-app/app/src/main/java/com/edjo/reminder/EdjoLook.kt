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
}
