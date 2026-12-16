package com.edjo.reminder

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color

/**
 * Edjo's character, as Mido settled it (Dec 16): a square dark screen with rounded corners and
 * two eyes, and nothing around them. No head, no ears, no body — the screen is the character.
 *
 * [content] is the layer for the day the screen has to show something other than a face (an
 * info card, a picture). It sits inside the screen and the eyes step back while it is there, so
 * the same component covers both without a second character.
 */
@Composable
fun EdjoFaceScreen(
    mood: EdjoMood,
    modifier: Modifier = Modifier,
    face: EdjoFaceSpec = EdjoFace.current,
    content: (@Composable BoxScope.() -> Unit)? = null
) {
    val pose = rememberFacePose(mood, face)
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val side = minOf(size.width, size.height)
            val left = (size.width - side) / 2f
            val top = (size.height - side) / 2f
            val radius = side * SCREEN_CORNER
            val bezel = side * 0.012f
            // the bezel: a thin, slightly lighter edge, so the screen reads as a display
            drawRoundRect(
                color = BEZEL,
                topLeft = Offset(left, top),
                size = Size(side, side),
                cornerRadius = CornerRadius(radius, radius)
            )
            drawRoundRect(
                color = face.screen,
                topLeft = Offset(left + bezel, top + bezel),
                size = Size(side - bezel * 2f, side - bezel * 2f),
                cornerRadius = CornerRadius(radius - bezel, radius - bezel)
            )
            val inner = side - bezel * 2f
            drawFace(
                pose = if (content != null) pose.copy(eyeFade = 0.9f) else pose,
                face = face,
                spinnerDeg = pose.spin,
                x = left + bezel,
                y = top + bezel,
                w = inner,
                h = inner,
                r = radius - bezel,
                drawScreen = false
            )
        }
        content?.invoke(this)
    }
}

/** how round the screen's corners are, as a fraction of its side */
private const val SCREEN_CORNER = 0.22f
private val BEZEL = Color(0xFF1C1C28)
