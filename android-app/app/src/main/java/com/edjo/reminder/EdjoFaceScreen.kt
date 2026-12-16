package com.edjo.reminder

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * What the screen can show instead of a face. The catalog's info_card / image_view states use
 * these: the eyes step back, the content comes up, and the eyes come back when it leaves.
 */
sealed interface EdjoScreenContent {
    /** a short piece of information: a title and up to a few lines */
    data class Card(val title: String, val lines: List<String>) : EdjoScreenContent

    /** a picture, filling the screen */
    data class Picture(val image: ImageBitmap) : EdjoScreenContent
}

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
    content: EdjoScreenContent? = null,
    level: Float = 0f,
    /** the screen is the device, as in EMO: no floating card, the dark area is the edge itself */
    bleed: Boolean = false
) {
    val pose = rememberFacePose(mood, face)
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val side = minOf(size.width, size.height)
            val left = (size.width - side) / 2f
            val top = (size.height - side) / 2f
            // full-bleed: the screen runs to the edges, so the eye keeps EMO's share of the
            // whole screen instead of a card's share of a smaller square
            val radius = if (bleed) 0f else side * SCREEN_CORNER
            val bezel = if (bleed) 0f else side * 0.012f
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
                drawScreen = false,
                level = level,
                mouthAllowed = EdjoLook.SHOW_MOUTH && mood in EdjoLook.MOUTH_STATES
            )
        }
        // the content layer: fades and grows in over 220 ms, and the eyes stay faded behind it
        AnimatedVisibility(
            visible = content != null,
            enter = fadeIn(tween(220)) + scaleIn(tween(220), initialScale = 0.92f),
            exit = fadeOut(tween(180)) + scaleOut(tween(180), targetScale = 0.94f)
        ) {
            Box(Modifier.fillMaxSize().padding(14.dp), contentAlignment = Alignment.Center) {
                when (val shown = content) {
                    is EdjoScreenContent.Card -> CardFace(shown)
                    is EdjoScreenContent.Picture -> Image(
                        bitmap = shown.image,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(22.dp))
                    )
                    null -> Unit
                }
            }
        }
    }
}

@Composable
private fun CardFace(card: EdjoScreenContent.Card) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Color(0xFF15151F))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(card.title, color = Color(0xFFF2F4FF), fontSize = 16.sp, fontWeight = FontWeight.Bold)
        card.lines.forEach { line ->
            Text(line, color = Color(0xFFC9B8FF), fontSize = 13.sp)
        }
    }
}

/** how round the screen's corners are, as a fraction of its side */
private const val SCREEN_CORNER = 0.22f
private val BEZEL = Color(0xFF17171C)
