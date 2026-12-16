package com.edjo.reminder

import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.CubicBezierEasing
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
enum class EdjoMood { IDLE, WAVE, THINK, HAPPY, ANGRY, SAD, LOVE }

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
    val tilt: Float
    val wave: Float
    if (reduceMotion) {
        breath = 1f; blink = 1f; tilt = 0f; wave = 0f
    } else {
        val t = rememberInfiniteTransition(label = "edjo")
        breath = t.animateFloat(
            0.982f, 1.018f,
            infiniteRepeatable(
                tween(3200, easing = CubicBezierEasing(0.37f, 0f, 0.63f, 1f)),
                RepeatMode.Reverse
            ),
            label = "breath"
        ).value
        tilt = t.animateFloat(
            -1.6f, 1.6f,
            infiniteRepeatable(
                tween(3400, easing = CubicBezierEasing(0.45f, 0f, 0.55f, 1f)),
                RepeatMode.Reverse
            ),
            label = "tilt"
        ).value
        blink = t.animateFloat(
            1f, 1f,
            infiniteRepeatable(
                keyframes {
                    durationMillis = 5600
                    1f at 0
                    1f at 4700
                    0.06f at 4860 using CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
                    1f at 5060 using CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
                },
                RepeatMode.Restart
            ),
            label = "blink"
        ).value
        wave = if (mood == EdjoMood.WAVE) {
            t.animateFloat(
                -38f, -14f,
                infiniteRepeatable(
                    tween(700, easing = CubicBezierEasing(0.45f, 0f, 0.55f, 1f)),
                    RepeatMode.Reverse
                ),
                label = "wave"
            ).value
        } else 0f
    }

    Canvas(modifier = modifier) {
        val s = size.width / 900f
        scale(s, s, pivot = Offset.Zero) {
            drawEdjoRobotFrame(mood, breath, blink, tilt, wave)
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

internal fun DrawScope.drawEdjoRobotFrame(
    mood: EdjoMood,
    breath: Float = 1f,
    blink: Float = 1f,
    tilt: Float = 0f,
    wave: Float = 0f
) {
    scale(breath, breath, pivot = Offset(450f, 760f)) {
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
        drawArm(x = 281f, y = 611f, waveDeg = wave)
        drawArm(x = 560f, y = 611f, waveDeg = 0f)
        circleOutlined(302f, 729f, 26f, White)
        circleOutlined(596f, 729f, 26f, White)

        // head tilts a hair with the breathing, around its own centre
        rotate(tilt, pivot = Offset(450f, 360f)) {
        rounded(235f, 181f, 429f, 358f, 100f, White)
        rounded(300f, 250f, 300f, 250f, 70f, Visor)

        // eyes: happy = arcs, thinking = looking up, otherwise open with a blink
        when (mood) {
            EdjoMood.HAPPY -> {
                happyEye(324f)
                happyEye(487f)
            }
            EdjoMood.ANGRY -> {
                angryEye(324f, left = true)
                angryEye(487f, left = false)
            }
            EdjoMood.SAD -> {
                sadEye(368f)
                sadEye(531f)
            }
            EdjoMood.LOVE -> {
                heartEye(368f, 359f)
                heartEye(531f, 359f)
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
            when (mood) {
                EdjoMood.ANGRY, EdjoMood.SAD -> {
                    moveTo(392f, 486f)
                    quadraticBezierTo(466f, 436f, 540f, 486f)
                }
                EdjoMood.LOVE -> {
                    moveTo(400f, 470f)
                    quadraticBezierTo(466f, 528f, 532f, 470f)
                }
                else -> {
                    moveTo(392f, 462f)
                    quadraticBezierTo(466f, 512f, 540f, 462f)
                }
            }
        }
        drawPath(smile, White, style = Stroke(width = 16f, cap = StrokeCap.Round))
        }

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

private fun DrawScope.drawArm(x: Float, y: Float, waveDeg: Float) {
    val pivot = Offset(x + 29f, y + 10f)
    rotate(waveDeg, pivot = pivot) {
        rounded(x, y, 58f, 88f, 28f, White)
    }
}

private fun DrawScope.angryEye(x: Float, left: Boolean) {
    val p = Path().apply {
        if (left) {
            moveTo(x + 8f, 396f)
            lineTo(x + 88f, 348f)
        } else {
            moveTo(x, 348f)
            lineTo(x + 80f, 396f)
        }
    }
    drawPath(p, White, style = Stroke(width = 22f, cap = StrokeCap.Round))
}

private fun DrawScope.sadEye(cx: Float) {
    drawCircle(White, radius = 40f, center = Offset(cx, 366f))
    drawRoundRect(
        color = Visor,
        topLeft = Offset(cx - 44f, 318f),
        size = Size(88f, 34f),
        cornerRadius = CornerRadius(20f, 20f)
    )
}

private fun DrawScope.heartEye(cx: Float, cy: Float) {
    val p = Path().apply {
        moveTo(cx, cy + 34f)
        cubicTo(cx - 54f, cy - 4f, cx - 40f, cy - 44f, cx, cy - 18f)
        cubicTo(cx + 40f, cy - 44f, cx + 54f, cy - 4f, cx, cy + 34f)
        close()
    }
    drawPath(p, Color(0xFFFF6B8B))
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

/**
 * Reads the tone of Edjo's own reply so the face matches what he just said, instead of a
 * random timer. The word lists stay short and obvious on purpose: when nothing matches the
 * face stays calm rather than guessing a mood.
 */
fun moodFromReply(text: String): EdjoMood {
    if (text.isBlank()) return EdjoMood.IDLE
    val t = text.lowercase()
    fun any(vararg words: String) = words.any { t.contains(it) }

    if (any("معلش", "زعل", "حزين", "للأسف", "خسارة", "sorry", "sad")) return EdjoMood.SAD
    if (any("ممنوع", "غلط", "خطأ", "مرفوض", "مش هينفع", "مش مسموح", "angry", "not allowed")) return EdjoMood.ANGRY
    if (any("بحبك", "حبيبي", "قلبي", "أحبك", "love", "وحشتني")) return EdjoMood.LOVE
    if (any("مبروك", "تمام", "خلص", "اتعمل", "جاهز", "نجحت", "done", "great")) return EdjoMood.HAPPY
    return EdjoMood.IDLE
}
