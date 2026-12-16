package com.edjo.reminder

import androidx.compose.ui.graphics.Color

/**
 * The face, in one place.
 *
 * Mido's direction: the face should read like EMO's — a dark screen, two big eyes that carry the
 * whole expression, no small decoration, and lots of short animation. The numbers below come
 * from the face spec document (canvas 1000x1000, eyes 32% x 38% with a 12% gap centred at 44%
 * height, mouth hidden by default at 22% x 8% on 72% height, transitions 180-320 ms on
 * cubic-bezier(0.22, 0.61, 0.36, 1), blink 120-160 ms every 3-7 s, saccades +/-6% / +/-4% every
 * 1.2-3.5 s, breathing 100% -> 102.5% every 2.4 s).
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
            screen = Color(0xFF0B0B14),
            vignette = Color(0xFF000000),
            glow = Color(0xFF7C4DFF),
            eyeTop = Color(0xFFFFFFFF),
            eyeBottom = Color(0xFFC9B8FF),
            eyeWidth = 0.32f,
            eyeHeight = 0.38f,
            eyeGap = 0.12f,
            eyeCentreY = 0.44f,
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
