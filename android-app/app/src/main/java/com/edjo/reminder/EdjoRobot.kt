package com.edjo.reminder

import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext

/** What Edjo is doing right now, taken from the real state of the call or the conversation. */
enum class EdjoMood { IDLE, WAVE, THINK, HAPPY }

/**
 * The Edjo robot as drawn in the mascot package / hero poster: white head with a dark visor,
 * two white eyes and a smile, violet ears, gold antenna, white body with a cyan chest, arms,
 * legs and violet shoes. Geometry is taken from the poster's own pixel measurements on a
 * 900x900 grid. Motion stops when the phone asks for reduced motion.
 */
@Composable
fun EdjoRobot(mood: EdjoMood, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val reduceMotion = remember {
        runCatching {
            Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }

    val breath: Float
    val blink: Float
    if (reduceMotion) {
        breath = 1f
        blink = 1f
    } else {
        val t = rememberInfiniteTransition(label = "edjo")
        breath = t.animateFloat(
            0.985f, 1.015f,
            infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "breath"
        ).value
        blink = t.animateFloat(
            1f, 1f,
            infiniteRepeatable(tween(5600, easing = FastOutSlowInEasing), RepeatMode.Restart),
            label = "blink"
        ).value
    }

    Canvas(modifier = modifier) {
        val s = size.width / 900f
        scale(s, s, pivot = Offset.Zero) {
            drawRobot(mood, breath, blink)
        }
    }
}

private val Ink = Color(0xFF0B0B14)
private val White = Color(0xFFF2F4FF)
private val Visor = Color(0xFF0F0F1E)
private val Violet = Color(0xFF6D4BFF)
private val Cyan = Color(0xFF22D3EE)
private val Gold = Color(0xFFF0C86E)
private const val OUTLINE = 14f

private fun DrawScope.rounded(x: Float, y: Float, w: Float, h: Float, r: Float, fill: Color) {
    drawRoundRect(color = Ink, topLeft = Offset(x - OUTLINE / 2, y - OUTLINE / 2),
        size = Size(w + OUTLINE, h + OUTLINE), cornerRadius = CornerRadius(r + OUTLINE / 2, r + OUTLINE / 2))
    drawRoundRect(color = fill, topLeft = Offset(x, y), size = Size(w, h), cornerRadius = CornerRadius(r, r))
}

private fun DrawScope.circleOutlined(cx: Float, cy: Float, r: Float, fill: Color) {
    drawCircle(color = Ink, radius = r + OUTLINE / 2, center = Offset(cx, cy))
    drawCircle(color = fill, radius = r, center = Offset(cx, cy))
}

private fun DrawScope.drawRobot(mood: EdjoMood, breath: Float, blink: Float) {
    scale(breath, breath, pivot = Offset(450f, 700f)) {
        // antenna
        rounded(433f, 135f, 33f, 31f, 8f, Violet)
        circleOutlined(450f, 103f, 35f, Gold)

        // ears
        rounded(183f, 318f, 37f, 94f, 18f, Violet)
        rounded(679f, 318f, 37f, 94f, 18f, Violet)

        // legs and shoes
        rounded(378f, 745f, 52f, 43f, 14f, White)
        rounded(470f, 745f, 51f, 43f, 14f, White)
        rounded(353f, 800f, 84f, 38f, 19f, Violet)
        rounded(462f, 800f, 84f, 38f, 19f, Violet)

        // body
        rounded(351f, 564f, 197f, 189f, 55f, White)
        rounded(397f, 610f, 105f, 66f, 16f, Cyan)

        // arms and hands (the left one waves in the wave state)
        drawArm(x = 281f, y = 611f, waving = mood == EdjoMood.WAVE)
        drawArm(x = 560f, y = 611f, waving = false)
        circleOutlined(302f, 729f, 26f, White)
        circleOutlined(596f, 729f, 26f, White)

        // head
        rounded(235f, 181f, 429f, 358f, 100f, White)
        rounded(300f, 250f, 300f, 250f, 70f, Visor)

        // eyes: happy = arcs, thinking = looking up, otherwise open with a blink
        when (mood) {
            EdjoMood.HAPPY -> {
                happyEye(324f)
                happyEye(487f)
            }
            else -> {
                val lift = if (mood == EdjoMood.THINK) -12f else 0f
                val r = 44f
                val squash = if (mood == EdjoMood.THINK) 1f else blink.coerceIn(0.15f, 1f)
                drawCircle(White, radius = r, center = Offset(368f, 359f + lift), alpha = 1f)
                drawCircle(White, radius = r, center = Offset(531f, 359f + lift), alpha = 1f)
                if (squash < 0.98f) {
                    // closed eye: draw the visor colour back over the middle of the eye
                    drawRoundRect(
                        color = Visor,
                        topLeft = Offset(368f - r, 359f - r * squash * 0.55f),
                        size = Size(r * 2, r * squash * 1.1f),
                        cornerRadius = CornerRadius(r, r)
                    )
                    drawRoundRect(
                        color = Visor,
                        topLeft = Offset(531f - r, 359f - r * squash * 0.55f),
                        size = Size(r * 2, r * squash * 1.1f),
                        cornerRadius = CornerRadius(r, r)
                    )
                }
            }
        }

        // smile
        val smile = Path().apply {
            moveTo(392f, 462f)
            quadraticBezierTo(466f, 512f, 540f, 462f)
        }
        drawPath(smile, White, style = Stroke(width = 16f, cap = StrokeCap.Round))

        // thinking dots above the head
        if (mood == EdjoMood.THINK) {
            listOf(Triple(300f, 130f, 13f), Triple(255f, 95f, 15f), Triple(205f, 55f, 17f)).forEach { (x, y, r) ->
                drawCircle(color = Ink, radius = r + 6f, center = Offset(x, y))
                drawCircle(color = Gold, radius = r, center = Offset(x, y))
            }
        }
        // sparkles when happy
        if (mood == EdjoMood.HAPPY) {
            sparkle(760f, 220f, 40f)
            sparkle(150f, 250f, 26f)
        }
    }
}

private fun DrawScope.drawArm(x: Float, y: Float, waving: Boolean) {
    val pivot = Offset(x + 29f, y + 10f)
    rotate(if (waving) -35f else 0f, pivot = pivot) {
        rounded(x, y, 58f, 88f, 28f, White)
    }
}

private fun DrawScope.happyEye(x: Float) {
    val p = Path().apply {
        moveTo(x, 390f)
        quadraticBezierTo(x + 44f, 322f, x + 88f, 390f)
    }
    drawPath(p, White, style = Stroke(width = 18f, cap = StrokeCap.Round))
}

private fun DrawScope.sparkle(cx: Float, cy: Float, r: Float) {
    val p = Path().apply {
        moveTo(cx, cy - r)
        quadraticBezierTo(cx + r * 0.22f, cy - r * 0.22f, cx + r, cy)
        quadraticBezierTo(cx + r * 0.22f, cy + r * 0.22f, cx, cy + r)
        quadraticBezierTo(cx - r * 0.22f, cy + r * 0.22f, cx - r, cy)
        quadraticBezierTo(cx - r * 0.22f, cy - r * 0.22f, cx, cy - r)
    }
    drawPath(p, Gold)
}
