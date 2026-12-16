package com.edjo.reminder

import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.getValue
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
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
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext

/** Everything Edjo can be doing. Each one is a pose built from the same drawing. */
enum class EdjoMood {
    IDLE, HELLO, LISTEN, THINK, TALK, HAPPY, LOVE, ANGRY, SAD,
    SUCCESS, FAIL, LOADING, BROWSING, READING
}

/** Eye shape on its own, so eyes can change without touching anything else. */
enum class EyeStyle { OPEN, ARC, HEART, STAR, SPINNER, SQUINT, CLOSED }

/** A small sign drawn on the visor itself, not beside the robot. */
enum class FaceIndicator { NONE, HOURGLASS, FILE, BROWSE, CHECK, CROSS, WAIT }

/**
 * One frame of the rig. Every part has its own value so parts move independently:
 * head tilt, eye shape/opening/look, brows, mouth opening and curve, arms, legs,
 * antenna glow and the face indicator.
 */
data class RobotPose(
    val eyes: EyeStyle = EyeStyle.OPEN,
    val eyeOpen: Float = 1f,
    val lookX: Float = 0f,
    val lookY: Float = 0f,
    val brow: Float = 0f,
    val mouthOpen: Float = 0f,
    val smile: Float = 1f,
    val headTilt: Float = 0f,
    val armL: Float = 0f,
    val armR: Float = 0f,
    val legPhase: Float = 0f,
    val antennaGlow: Float = 0f,
    val indicator: FaceIndicator = FaceIndicator.NONE,
    val bodyBob: Float = 0f
)

fun poseFor(mood: EdjoMood): RobotPose = when (mood) {
    EdjoMood.IDLE -> RobotPose()
    EdjoMood.HELLO -> RobotPose(eyes = EyeStyle.ARC, smile = 1f, armL = -38f, antennaGlow = 0.6f)
    EdjoMood.LISTEN -> RobotPose(eyeOpen = 1f, lookX = 0.5f, mouthOpen = 0f, smile = 0.5f, indicator = FaceIndicator.WAIT)
    EdjoMood.THINK -> RobotPose(eyes = EyeStyle.SQUINT, lookY = -0.6f, smile = 0.2f, indicator = FaceIndicator.HOURGLASS)
    EdjoMood.TALK -> RobotPose(mouthOpen = 0.7f, smile = 0.8f)
    EdjoMood.HAPPY -> RobotPose(eyes = EyeStyle.ARC, smile = 1.1f, antennaGlow = 0.8f)
    EdjoMood.LOVE -> RobotPose(eyes = EyeStyle.HEART, smile = 1.2f, antennaGlow = 0.9f)
    EdjoMood.ANGRY -> RobotPose(brow = 1f, smile = -0.9f, mouthOpen = 0.15f)
    EdjoMood.SAD -> RobotPose(eyeOpen = 0.65f, lookY = 0.5f, smile = -0.7f, headTilt = 3f)
    EdjoMood.SUCCESS -> RobotPose(eyes = EyeStyle.STAR, smile = 1.1f, indicator = FaceIndicator.CHECK, antennaGlow = 1f)
    EdjoMood.FAIL -> RobotPose(eyes = EyeStyle.SQUINT, smile = -0.8f, indicator = FaceIndicator.CROSS)
    EdjoMood.LOADING -> RobotPose(eyes = EyeStyle.SPINNER, smile = 0.3f, indicator = FaceIndicator.HOURGLASS)
    EdjoMood.BROWSING -> RobotPose(lookX = -0.7f, smile = 0.4f, indicator = FaceIndicator.BROWSE)
    EdjoMood.READING -> RobotPose(eyeOpen = 0.75f, lookY = 0.4f, smile = 0.5f, indicator = FaceIndicator.FILE)
}

/**
 * Edjo's robot, drawn from the mascot poster's own measurements on a 900x900 grid.
 * Every part is drawn separately so the rig can move each one on its own. Motion stops
 * when the phone asks for reduced motion.
 */
@Composable
fun EdjoRobot(mood: EdjoMood, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val reduceMotion = remember {
        runCatching {
            Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
    val base = poseFor(mood)

    var pose = base
    if (!reduceMotion) {
        val t = rememberInfiniteTransition(label = "edjo")
        val breath = t.animateFloat(
            0.985f, 1.015f,
            infiniteRepeatable(tween(3200, easing = CubicBezierEasing(0.37f, 0f, 0.63f, 1f)), RepeatMode.Reverse),
            label = "breath"
        ).value
        val headTilt = t.animateFloat(
            base.headTilt - 1.4f, base.headTilt + 1.4f,
            infiniteRepeatable(tween(3400, easing = CubicBezierEasing(0.45f, 0f, 0.55f, 1f)), RepeatMode.Reverse),
            label = "tilt"
        ).value
        val blink = t.animateFloat(
            1f, 1f,
            infiniteRepeatable(
                keyframes {
                    durationMillis = 5600
                    1f at 0
                    1f at 4700
                    0.05f at 4860 using CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
                    1f at 5060 using CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
                },
                RepeatMode.Restart
            ),
            label = "blink"
        ).value
        // eyes drift while listening, so he looks like he is following you
        val look = if (mood == EdjoMood.LISTEN || mood == EdjoMood.BROWSING) {
            t.animateFloat(-0.6f, 0.6f, infiniteRepeatable(tween(2400, easing = CubicBezierEasing(0.4f, 0f, 0.6f, 1f)), RepeatMode.Reverse), label = "look").value
        } else base.lookX
        // mouth flaps while he talks
        val mouth = if (mood == EdjoMood.TALK) {
            t.animateFloat(
                0.15f, 0.95f,
                infiniteRepeatable(tween(180, easing = CubicBezierEasing(0.35f, 0f, 0.65f, 1f)), RepeatMode.Reverse),
                label = "mouth"
            ).value
        } else base.mouthOpen
        val arm = if (mood == EdjoMood.HELLO) {
            t.animateFloat(-40f, -12f, infiniteRepeatable(tween(700, easing = CubicBezierEasing(0.45f, 0f, 0.55f, 1f)), RepeatMode.Reverse), label = "wave").value
        } else base.armL
        val spinner = t.animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = androidx.compose.animation.core.LinearEasing), RepeatMode.Restart), label = "spin").value
        val glow = t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(900, easing = CubicBezierEasing(0.4f, 0f, 0.6f, 1f)), RepeatMode.Reverse), label = "glow").value

        pose = base.copy(
            eyeOpen = base.eyeOpen * blink,
            lookX = look,
            mouthOpen = mouth,
            headTilt = headTilt,
            armL = arm,
            bodyBob = (breath - 1f) * 6f,
            antennaGlow = if (base.antennaGlow > 0f) glow else 0f,
            indicator = if (mood == EdjoMood.LOADING) FaceIndicator.HOURGLASS else base.indicator
        )
        if (mood == EdjoMood.LOADING) {
            pose = pose.copy(lookX = 0f, lookY = 0f, eyeOpen = 1f)
            drawSpinnerAngle = spinner
        } else {
            drawSpinnerAngle = 0f
        }
    } else {
        drawSpinnerAngle = 0f
    }

    // A little depth, not a 3D model: the whole figure leans a hair on two axes, which
    // reads as 3D on a normal phone and costs one layer.
    val leanX by animateFloatAsState(
        targetValue = if (reduceMotion) 0f else pose.headTilt * 0.6f,
        animationSpec = tween(900, easing = CubicBezierEasing(0.4f, 0f, 0.6f, 1f)),
        label = "leanX"
    )
    val leanY by animateFloatAsState(
        targetValue = if (reduceMotion) 0f else pose.lookX * 4f,
        animationSpec = tween(900, easing = CubicBezierEasing(0.4f, 0f, 0.6f, 1f)),
        label = "leanY"
    )

    Canvas(
        modifier = modifier.graphicsLayer {
            cameraDistance = 16f * density
            rotationX = leanX
            rotationY = leanY
        }
    ) {
        val s = size.width / 900f
        scale(s, s, pivot = Offset.Zero) {
            drawEdjoRobotFrame(pose, drawSpinnerAngle)
        }
    }
}

/** set only while the loading spinner is on screen */
private var drawSpinnerAngle: Float = 0f

/** The face's horizontal centre, derived so a narrower or wider screen still lines up. */
internal fun EdjoFaceSpec.faceMidX(): Float = (eyeLeftX + eyeRightX) / 2f

private val Ink = Color(0xFF0B0B14)
private val White = Color(0xFFF2F4FF)
private val Visor = Color(0xFF0F0F1E)
private val Violet = Color(0xFF6D4BFF)
private val Cyan = Color(0xFF22D3EE)
private val Gold = Color(0xFFF0C86E)
private const val OUTLINE = 14f

internal fun DrawScope.drawEdjoRobotFrame(
    pose: RobotPose,
    spinnerDeg: Float = 0f,
    face: EdjoFaceSpec = EdjoFace.current
) {
    translate(0f, pose.bodyBob) {
        // antenna (own glow)
        rounded(433f, 135f, 33f, 31f, 8f, Violet)
        if (pose.antennaGlow > 0f) {
            drawCircle(color = Gold.copy(alpha = 0.35f * pose.antennaGlow), radius = 52f, center = Offset(450f, 103f))
        }
        circleOutlined(450f, 103f, 35f, Gold)

        // ears
        rounded(183f, 318f, 37f, 94f, 18f, Violet)
        rounded(679f, 318f, 37f, 94f, 18f, Violet)

        // legs and shoes (legs can swing a little on their own)
        rotate(pose.legPhase, pivot = Offset(450f, 760f)) {
            rounded(378f, 745f, 52f, 43f, 14f, White)
            rounded(470f, 745f, 51f, 43f, 14f, White)
            rounded(353f, 800f, 84f, 38f, 19f, Violet)
            rounded(462f, 800f, 84f, 38f, 19f, Violet)
        }

        // body
        rounded(351f, 564f, 197f, 189f, 55f, White)
        rounded(397f, 610f, 105f, 66f, 16f, Cyan)

        // arms: left and right move independently
        drawArm(x = 281f, y = 611f, angle = pose.armL)
        drawArm(x = 560f, y = 611f, angle = pose.armR)
        circleOutlined(302f, 729f, 26f, White)
        circleOutlined(596f, 729f, 26f, White)

        // head
        rotate(pose.headTilt, pivot = Offset(450f, 360f)) {
            rounded(235f, 181f, 429f, 358f, 100f, White)
            // soft key light on the shell, so the white face does not look flat
            drawCircle(
                color = Color(0x0CFFFFFF),
                radius = 150f,
                center = Offset(330f, 250f)
            )
            rounded(face.screenX, face.screenY, face.screenW, face.screenH, face.screenCorner, face.screen)

            drawEyes(pose, spinnerDeg, face)
            drawBrows(pose, face)
            drawMouth(pose, face)
            drawIndicator(pose, face)
        }
    }
}

private fun DrawScope.drawEyes(pose: RobotPose, spinnerDeg: Float, face: EdjoFaceSpec) {
    val dx = pose.lookX * face.eyeLookShift
    val dy = pose.lookY * face.eyeLookShift
    val lx = face.eyeLeftX + dx
    val rx = face.eyeRightX + dx
    val cy = face.eyeY + dy
    val halfW = face.eyeW / 2f
    when (pose.eyes) {
        EyeStyle.OPEN, EyeStyle.CLOSED -> {
            val h = face.eyeH * pose.eyeOpen.coerceIn(0.05f, 1f)
            listOf(lx, rx).forEach { cx ->
                drawRoundRect(
                    color = face.highlight,
                    topLeft = Offset(cx - halfW, cy - h / 2f),
                    size = Size(face.eyeW, h),
                    cornerRadius = CornerRadius(halfW, halfW)
                )
            }
        }
        EyeStyle.SQUINT -> {
            listOf(lx, rx).forEach { cx ->
                drawRoundRect(
                    color = face.highlight,
                    topLeft = Offset(cx - halfW, cy - face.squintH / 2f),
                    size = Size(face.eyeW, face.squintH),
                    cornerRadius = CornerRadius(face.squintH / 2f, face.squintH / 2f)
                )
            }
        }
        EyeStyle.ARC -> {
            listOf(lx - halfW, rx - halfW).forEach { x ->
                val p = Path().apply {
                    moveTo(x, cy + face.arcLift)
                    quadraticBezierTo(x + halfW, cy - face.arcDip, x + face.eyeW, cy + face.arcLift)
                }
                drawPath(p, face.highlight, style = Stroke(width = face.arcStroke, cap = StrokeCap.Round))
            }
        }
        EyeStyle.HEART -> {
            listOf(lx, rx).forEach { cx -> heart(cx, cy, face.heartScale, face.warn) }
        }
        EyeStyle.STAR -> {
            listOf(lx, rx).forEach { cx -> star(cx, cy, face.starRadius, face.accent) }
        }
        EyeStyle.SPINNER -> {
            listOf(lx, rx).forEach { cx ->
                drawCircle(face.highlight, radius = face.spinnerRadius, center = Offset(cx, cy), style = Stroke(width = face.spinnerStroke))
                drawArc(
                    color = face.accent,
                    startAngle = spinnerDeg,
                    sweepAngle = 110f,
                    useCenter = false,
                    topLeft = Offset(cx - face.spinnerRadius, cy - face.spinnerRadius),
                    size = Size(face.spinnerRadius * 2f, face.spinnerRadius * 2f),
                    style = Stroke(width = face.spinnerStroke, cap = StrokeCap.Round)
                )
            }
        }
    }
}

private fun DrawScope.drawBrows(pose: RobotPose, face: EdjoFaceSpec) {
    if (pose.brow <= 0f) return
    val lift = face.browLift * pose.brow
    listOf(face.browLeftX to 1f, face.browRightX to -1f).forEach { (x, dir) ->
        val p = Path().apply {
            moveTo(x, face.browY + lift * 0.3f)
            lineTo(x + face.browLength, face.browY - lift * dir * 0.3f)
        }
        drawPath(p, face.highlight.copy(alpha = 0.9f), style = Stroke(width = face.browStroke, cap = StrokeCap.Round))
    }
}

private fun DrawScope.drawMouth(pose: RobotPose, face: EdjoFaceSpec) {
    if (pose.mouthOpen > 0.08f) {
        // open mouth: a rounded shape whose height follows the voice
        val h = face.mouthOpenBase + face.mouthOpenGain * pose.mouthOpen
        val w = face.mouthOpenWidth
        drawRoundRect(
            color = face.highlight,
            topLeft = Offset(face.faceMidX() - w / 2f, face.mouthOpenTop),
            size = Size(w, h),
            cornerRadius = CornerRadius(w / 2f, h / 2f)
        )
        return
    }
    val curve = face.mouthCurve * pose.smile
    val p = Path().apply {
        moveTo(face.faceMidX() - face.mouthHalfWidth, face.mouthY)
        quadraticBezierTo(face.faceMidX(), face.mouthY + curve, face.faceMidX() + face.mouthHalfWidth, face.mouthY)
    }
    drawPath(p, face.highlight, style = Stroke(width = face.mouthStroke, cap = StrokeCap.Round))
}

private fun DrawScope.drawIndicator(pose: RobotPose, face: EdjoFaceSpec) {
    when (pose.indicator) {
        FaceIndicator.NONE -> Unit
        FaceIndicator.HOURGLASS -> {
            // hourglass sitting on the visor, top right
            val cx = 450f
            val cy = 288f
            val p = Path().apply {
                moveTo(cx - 17f, cy - 20f); lineTo(cx + 17f, cy - 20f)
                lineTo(cx - 17f, cy + 20f); lineTo(cx + 17f, cy + 20f); close()
            }
            drawPath(p, face.accent)
        }
        FaceIndicator.FILE -> {
            val x = 424f; val y = 262f
            drawRoundRect(color = face.highlight, topLeft = Offset(x, y), size = Size(52f, 60f), cornerRadius = CornerRadius(9f, 9f))
            drawRoundRect(color = face.screen, topLeft = Offset(x + 9f, y + 13f), size = Size(34f, 5f), cornerRadius = CornerRadius(2.5f, 2.5f))
            drawRoundRect(color = face.screen, topLeft = Offset(x + 9f, y + 26f), size = Size(34f, 5f), cornerRadius = CornerRadius(2.5f, 2.5f))
            drawRoundRect(color = face.screen, topLeft = Offset(x + 9f, y + 39f), size = Size(22f, 5f), cornerRadius = CornerRadius(2.5f, 2.5f))
        }
        FaceIndicator.BROWSE -> {
            val cx = 450f; val cy = 286f
            drawCircle(face.highlight, radius = 24f, center = Offset(cx, cy), style = Stroke(width = 7f))
            drawLine(face.highlight, Offset(cx - 24f, cy), Offset(cx + 24f, cy), strokeWidth = 6f)
            drawOval(face.highlight, topLeft = Offset(cx - 11f, cy - 24f), size = Size(22f, 48f), style = Stroke(width = 6f))
        }
        FaceIndicator.CHECK -> {
            val p = Path().apply {
                moveTo(424f, 292f); lineTo(444f, 312f); lineTo(478f, 268f)
            }
            drawPath(p, face.success, style = Stroke(width = 14f, cap = StrokeCap.Round))
        }
        FaceIndicator.CROSS -> {
            drawLine(face.warn, Offset(430f, 272f), Offset(472f, 308f), strokeWidth = 14f, cap = StrokeCap.Round)
            drawLine(face.warn, Offset(472f, 272f), Offset(430f, 308f), strokeWidth = 14f, cap = StrokeCap.Round)
        }
        FaceIndicator.WAIT -> {
            // three small dots, the "I'm listening" tell
            listOf(424f, 450f, 476f).forEachIndexed { i, x ->
                drawCircle(face.highlight.copy(alpha = 0.55f + 0.15f * i), radius = 7f, center = Offset(x, 288f))
            }
        }
    }
}

private fun DrawScope.rounded(x: Float, y: Float, w: Float, h: Float, r: Float, fill: Color) {
    drawRoundRect(
        color = Ink,
        topLeft = Offset(x - OUTLINE / 2, y - OUTLINE / 2),
        size = Size(w + OUTLINE, h + OUTLINE),
        cornerRadius = CornerRadius(r + OUTLINE / 2, r + OUTLINE / 2)
    )
    drawRoundRect(color = fill, topLeft = Offset(x, y), size = Size(w, h), cornerRadius = CornerRadius(r, r))
}

private fun DrawScope.circleOutlined(cx: Float, cy: Float, r: Float, fill: Color) {
    drawCircle(color = Ink, radius = r + OUTLINE / 2, center = Offset(cx, cy))
    drawCircle(color = fill, radius = r, center = Offset(cx, cy))
}

private fun DrawScope.drawArm(x: Float, y: Float, angle: Float) {
    val pivot = Offset(x + 29f, y + 10f)
    rotate(angle, pivot = pivot) {
        rounded(x, y, 58f, 88f, 28f, White)
    }
}

private fun DrawScope.heart(cx: Float, cy: Float, scale: Float, color: Color) {
    val p = Path().apply {
        moveTo(cx, cy + 34f * scale)
        cubicTo(cx - 54f * scale, cy - 4f * scale, cx - 40f * scale, cy - 44f * scale, cx, cy - 18f * scale)
        cubicTo(cx + 40f * scale, cy - 44f * scale, cx + 54f * scale, cy - 4f * scale, cx, cy + 34f * scale)
        close()
    }
    drawPath(p, color)
}

private fun DrawScope.star(cx: Float, cy: Float, r: Float, color: Color) {
    val p = Path()
    for (i in 0 until 10) {
        val angle = Math.toRadians((i * 36 - 90).toDouble())
        val radius = if (i % 2 == 0) r else r * 0.45f
        val x = cx + (radius * Math.cos(angle)).toFloat()
        val y = cy + (radius * Math.sin(angle)).toFloat()
        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
    }
    p.close()
    drawPath(p, color)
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
    if (any("ممنوع", "غلط", "خطأ", "مرفوض", "مش هينفع", "مش مسموح", "angry")) return EdjoMood.ANGRY
    if (any("بحبك", "حبيبي", "قلبي", "أحبك", "love", "وحشتني")) return EdjoMood.LOVE
    if (any("خلص", "اتعمل", "نجحت", "تم بنجاح", "done", "success")) return EdjoMood.SUCCESS
    if (any("فشل", "معرفتش", "failed", "error")) return EdjoMood.FAIL
    if (any("بفتح الملف", "بقرا", "reading")) return EdjoMood.READING
    if (any("ببحث", "بدور", "browsing")) return EdjoMood.BROWSING
    if (any("مبروك", "تمام", "جاهز", "great")) return EdjoMood.HAPPY
    return EdjoMood.IDLE
}
