package com.edjo.reminder

import androidx.compose.ui.graphics.Color

/**
 * Everything about how Edjo's face looks, in one place.
 *
 * Mido is moving the face towards an EMO-style screen face: a dark screen, big eyes that carry
 * the expression, and lots of short animation. When those specs land, the eyes, the mouth and
 * the screen change here and nowhere else — no screen draws its own face.
 *
 * All numbers are on the robot's 900x900 drawing grid, the same one the poster is measured on.
 */
data class EdjoFaceSpec(
    // the screen the face is drawn on
    val screen: Color,
    val screenX: Float,
    val screenY: Float,
    val screenW: Float,
    val screenH: Float,
    val screenCorner: Float,
    // what the face itself is drawn in
    val faceInk: Color,
    val highlight: Color,
    val accent: Color,
    val success: Color,
    val warn: Color,
    // eyes
    val eyeLeftX: Float,
    val eyeRightX: Float,
    val eyeY: Float,
    val eyeW: Float,
    val eyeH: Float,
    val eyeCorner: Float,
    val eyeLookShift: Float,
    val squintH: Float,
    val arcStroke: Float,
    val arcDip: Float,
    val arcLift: Float,
    val spinnerRadius: Float,
    val spinnerStroke: Float,
    val starRadius: Float,
    val heartScale: Float,
    // brows
    val browLeftX: Float,
    val browRightX: Float,
    val browY: Float,
    val browLength: Float,
    val browStroke: Float,
    val browLift: Float,
    // mouth
    val mouthY: Float,
    val mouthHalfWidth: Float,
    val mouthStroke: Float,
    val mouthCurve: Float,
    val mouthOpenWidth: Float,
    val mouthOpenTop: Float,
    val mouthOpenBase: Float,
    val mouthOpenGain: Float
) {
    companion object {
        /**
         * The poster robot as it is drawn today. This is the single place to change the face:
         * swap the values here (or assign another spec in [EdjoFace]) and every screen follows.
         */
        val Poster = EdjoFaceSpec(
            screen = Color(0xFF0F0F1E),
            screenX = 300f, screenY = 250f, screenW = 300f, screenH = 250f, screenCorner = 70f,
            faceInk = Color(0xFF0B0B14),
            highlight = Color(0xFFF2F4FF),
            accent = Color(0xFFF0C86E),
            success = Color(0xFF3DDC84),
            warn = Color(0xFFFF6B6B),
            eyeLeftX = 368f, eyeRightX = 531f, eyeY = 359f,
            eyeW = 88f, eyeH = 88f, eyeCorner = 44f, eyeLookShift = 14f,
            squintH = 36f, arcStroke = 18f, arcDip = 46f, arcLift = 26f,
            spinnerRadius = 34f, spinnerStroke = 12f, starRadius = 44f, heartScale = 1f,
            browLeftX = 320f, browRightX = 492f, browY = 292f,
            browLength = 78f, browStroke = 14f, browLift = 60f,
            mouthY = 462f, mouthHalfWidth = 74f, mouthStroke = 16f, mouthCurve = 50f,
            mouthOpenWidth = 96f, mouthOpenTop = 448f, mouthOpenBase = 18f, mouthOpenGain = 62f
        )
    }
}

/**
 * The face every screen draws. Assign a different spec here and the whole app follows on the
 * next frame; nothing else hard-codes an eye, a mouth or a screen colour.
 */
object EdjoFace {
    @Volatile
    var current: EdjoFaceSpec = EdjoFaceSpec.Poster
}
