package com.edjo.reminder

import androidx.compose.ui.graphics.Color

/**
 * The face, in one place.
 *
 * Mido's direction (Dec 16, second pass): the eyes must be EMO's shape exactly, not circles and
 * not big. The eye numbers below are measured from LivingAI's own EMO renders, not estimated:
 * a front-facing render (living.ai/wp-content/uploads/2020/12/Details03.jpg, the neutral face)
 * gives eyes of 16x16 px in a 63 px screen, a 7 px gap and a corner radius of 4.3 px, and the
 * same proportions hold on the 6x upscale (97x97 eyes, 39 px gap, 28-30 px corner). So: square
 * eyes, side 0.25 of the screen, gap 0.44 of an eye, corners 0.30 of an eye, centred at 49% of
 * the screen height. The eye colour is the cyan the renders show, RGB 32/250/253.
 *
 * Motion keeps the earlier spec (transitions 180-320 ms on cubic-bezier(0.22, 0.61, 0.36, 1),
 * blink 120-160 ms every 3-7 s, saccades +/-6% / +/-4% every 1.2-3.5 s, breathing 100% -> 102.5%
 * every 2.4 s).
 *
 * The robot itself (head, ears, body) does not change here; this is the face only.
 */
data class EdjoFaceSpec(
    // the screen the face is drawn on
    val screen: Color,
    val vignette: Color,
    val glow: Color,
    // the eyes: the whole face
    val eyeTop: Color,
    val eyeBottom: Color,
    val eyeWidth: Float,
    val eyeHeight: Float,
    val eyeGap: Float,
    val eyeCentreY: Float,
    /** the corner radius, as a fraction of the eye's width: 0.5 is a capsule, 0.3 is EMO's squircle */
    val eyeCorner: Float,
    val eyeOutline: Float,
    val eyeGlow: Float,
    val shine: Float,
    // the mouth: an exception, hidden unless a state asks for it
    val mouthWidth: Float,
    val mouthHeight: Float,
    val mouthCentreY: Float,
    val mouthAlpha: Float,
    // motion, all in the units of the spec
    val blinkCloseMs: IntRange,
    val blinkOpenMs: Int,
    val blinkGapMs: IntRange,
    val doubleBlinkChance: Float,
    val saccadeX: Float,
    val saccadeY: Float,
    val saccadeEveryMs: IntRange,
    val saccadeMoveMs: IntRange,
    val breathMs: Int,
    val breathGain: Float,
    val settleMs: Int
) {
    companion object {
        /** The face Edjo draws everywhere. Change it here and every screen follows. */
        val Emo = EdjoFaceSpec(
            screen = Color(0xFF050506),
            vignette = Color(0xFF000000),
            glow = Color(0xFF7C4DFF),
            eyeTop = Color(0xFFE8FFFF),
            eyeBottom = Color(0xFF20FAFD),
            // the eye is 25.4% of the screen width, which is EMO's own measured share: 16 px of a
            // 63 px screen in LivingAI's front-facing render
            eyeWidth = 0.254f,
            eyeHeight = 0.254f,
            eyeGap = 0.11f,
            eyeCentreY = 0.49f,
            eyeCorner = 0.30f,
            eyeOutline = 0.02f,
            eyeGlow = 0.06f,
            shine = 0.04f,
            mouthWidth = 0.22f,
            mouthHeight = 0.08f,
            mouthCentreY = 0.72f,
            mouthAlpha = 0.85f,
            blinkCloseMs = 120..160,
            blinkOpenMs = 90,
            blinkGapMs = 3000..7000,
            doubleBlinkChance = 0.10f,
            saccadeX = 0.06f,
            saccadeY = 0.04f,
            saccadeEveryMs = 1200..3500,
            saccadeMoveMs = 180..260,
            breathMs = 2400,
            breathGain = 0.025f,
            settleMs = 240
        )
    }
}

/**
 * The face every screen draws. Assign a different spec here and the whole app follows; nothing
 * else hard-codes an eye, a mouth or a screen colour.
 */
object EdjoFace {
    @Volatile
    var current: EdjoFaceSpec = EdjoFaceSpec.Emo
}
