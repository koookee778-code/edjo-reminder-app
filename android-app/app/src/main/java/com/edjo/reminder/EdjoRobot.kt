package com.edjo.reminder

import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * The face's states, named exactly as the EMO animation catalog names them, so the two documents
 * and the code use one vocabulary. The catalog's 40 come first; [charging] and [reminder] are
 * Edjo's own (a charging phone and a reminder have to show something, and the catalog has no
 * state for either).
 */
enum class EdjoMood {
    // 1-14: the work loop
    idle, thinking, listen, speaking, loading, file_open, reading, browsing, done, error,
    confused, approval_wait, quiet, sleep,
    // 15-24: feelings
    happy, sad, angry, love, startled, scared, excited, upset, laser, greeting,
    // 25-35: work detail
    memory_search, tool_run, download, upload, screenshot, voice_call, wake_up,
    low_battery, offline,
    // 36-40: showing something
    info_card, image_view, data_view, source_view, media_playing, celebrate, explore,
    // Edjo's own
    charging, reminder
}

/**
 * The catalog's families Edjo does not build in this version: animals, games, holidays and the
 * music set. They stay here, switched off, so the vocabulary is complete and nothing looks
 * forgotten. Nothing reads this list at runtime.
 */
val EDJO_DISABLED_FAMILIES: List<String> = listOf(
    "animals (16)", "music (8)", "games (11)", "holidays (16)", "other (2)"
)

/** How the eyes are drawn. The eyes are the face, so every state is one of these plus a pose. */
enum class EyeStyle { CAPSULE, ARC, LINE, HEART, DOT, WINK, LASER, SPIN, CHECK, CROSS }

/**
 * One frame of the rig. Every part has its own value so parts move independently. The face
 * values are all fractions of the face canvas, so a wider or narrower screen keeps the same
 * proportions.
 */
data class RobotPose(
    val eyes: EyeStyle = EyeStyle.CAPSULE,
    val eyeOpen: Float = 1f,
    val eyeStretch: Float = 1f,
    val eyeTilt: Float = 0f,
    val eyeSquare: Float = 0f,
    val eyeAsym: Float = 0f,
    val eyeFade: Float = 0f,
    val lookX: Float = 0f,
    val lookY: Float = 0f,
    val lookSplit: Float = 0f,
    val spin: Float = 0f,
    val mouthOpen: Float = 0f,
    val mouthLine: Float = 0f,
    val smile: Float = 0f,
    val glow: Float = 0f,
    val screenDim: Float = 0f,
    val headTilt: Float = 0f,
    val armL: Float = 0f,
    val armR: Float = 0f,
    val legPhase: Float = 0f,
    val antennaGlow: Float = 0f,
    val bodyBob: Float = 0f,
    val breath: Float = 1f,
    val flash: Float = 0f
)

/**
 * The pose each state asks for. Shapes and small offsets come from the state table in the
 * catalog; the motion on top of them (blink, saccade, breathing) lives in [rememberFacePose].
 */
fun poseFor(mood: EdjoMood): RobotPose = when (mood) {
    EdjoMood.idle -> RobotPose()
    EdjoMood.thinking -> RobotPose(eyeStretch = 0.88f, eyeSquare = 0.2f, lookY = -0.03f, glow = 0.2f)
    EdjoMood.listen -> RobotPose(eyeStretch = 1.06f, lookX = 0.03f, lookY = -0.02f, glow = 0.5f)
    EdjoMood.speaking -> RobotPose(mouthOpen = 0.5f)
    EdjoMood.loading -> RobotPose(eyes = EyeStyle.SPIN, glow = 0.3f)
    EdjoMood.file_open -> RobotPose(eyeStretch = 0.75f, lookY = 0.02f, glow = 0.3f)
    EdjoMood.reading -> RobotPose(eyeStretch = 0.7f, eyeOpen = 0.9f, lookY = 0.03f)
    EdjoMood.browsing -> RobotPose(lookX = -0.05f, lookY = -0.02f)
    EdjoMood.done -> RobotPose(eyes = EyeStyle.CHECK, mouthOpen = 0.35f, glow = 0.6f, flash = 0.15f)
    EdjoMood.error -> RobotPose(eyes = EyeStyle.CROSS, eyeAsym = 0.2f, eyeTilt = -4f)
    EdjoMood.confused -> RobotPose(eyeAsym = 0.35f, eyeTilt = -8f, eyeStretch = 0.95f)
    EdjoMood.approval_wait -> RobotPose(eyeStretch = 0.92f, eyeSquare = 0.2f, lookY = 0.03f, glow = 0.6f)
    EdjoMood.quiet -> RobotPose(eyeOpen = 0.45f, lookY = 0.02f)
    EdjoMood.sleep -> RobotPose(eyes = EyeStyle.LINE, screenDim = 0.2f)
    EdjoMood.happy -> RobotPose(eyes = EyeStyle.ARC, glow = 0.5f, antennaGlow = 0.8f)
    EdjoMood.sad -> RobotPose(eyeTilt = 9f, eyeStretch = 0.94f, headTilt = 3f, mouthLine = 1f, smile = -1f)
    EdjoMood.angry -> RobotPose(eyeStretch = 0.75f, eyeSquare = 0.5f, eyeTilt = -9f, mouthLine = 1f)
    EdjoMood.love -> RobotPose(eyes = EyeStyle.HEART, glow = 0.8f, antennaGlow = 0.9f)
    EdjoMood.startled -> RobotPose(eyeStretch = 1.15f, flash = 0.5f)
    EdjoMood.scared -> RobotPose(eyeStretch = 1.1f, eyeSquare = 0.1f, flash = 0.3f)
    EdjoMood.excited -> RobotPose(eyes = EyeStyle.ARC, eyeStretch = 1.15f, glow = 0.7f, antennaGlow = 1f)
    EdjoMood.upset -> RobotPose(eyeSquare = 0.3f, eyeTilt = -6f, mouthLine = 1f, smile = -0.4f)
    EdjoMood.laser -> RobotPose(eyes = EyeStyle.LASER, glow = 0.9f)
    EdjoMood.greeting -> RobotPose(eyeStretch = 1.1f, mouthOpen = 0.25f, glow = 0.6f, armL = -38f)
    EdjoMood.memory_search -> RobotPose(eyeSquare = 0.1f, lookX = 0.02f, glow = 0.3f)
    EdjoMood.tool_run -> RobotPose(eyeStretch = 0.85f, eyeSquare = 0.25f, glow = 0.2f)
    EdjoMood.download -> RobotPose(eyeStretch = 0.8f, lookY = 0.04f, glow = 0.3f)
    EdjoMood.upload -> RobotPose(eyeStretch = 0.8f, lookY = -0.04f, glow = 0.3f)
    EdjoMood.screenshot -> RobotPose(eyeOpen = 0.8f, flash = 0.5f)
    EdjoMood.voice_call -> RobotPose(glow = 0.4f)
    EdjoMood.wake_up -> RobotPose(eyeStretch = 1.08f, flash = 0.5f)
    EdjoMood.low_battery -> RobotPose(eyeStretch = 0.8f, eyeFade = 0.5f, lookY = 0.03f)
    EdjoMood.offline -> RobotPose(eyes = EyeStyle.DOT)
    EdjoMood.info_card -> RobotPose(eyeFade = 0.7f, lookY = 0.02f)
    EdjoMood.image_view -> RobotPose(eyeFade = 0.8f)
    EdjoMood.data_view -> RobotPose(eyeFade = 0.7f, lookY = 0.02f)
    EdjoMood.source_view -> RobotPose(eyeFade = 0.6f, lookY = 0.03f)
    EdjoMood.media_playing -> RobotPose(eyes = EyeStyle.ARC, glow = 0.4f)
    EdjoMood.celebrate -> RobotPose(eyes = EyeStyle.ARC, armL = -30f, armR = 30f, antennaGlow = 1f)
    EdjoMood.explore -> RobotPose(lookX = -0.05f, lookY = -0.02f)
    EdjoMood.charging -> RobotPose(lookY = 0.04f, glow = 0.7f)
    EdjoMood.reminder -> RobotPose(eyeStretch = 1.04f, glow = 0.5f, antennaGlow = 0.6f)
}

/**
 * Edjo's robot, drawn from the mascot poster's own measurements on a 900x900 grid. The body is
 * unchanged; the face comes entirely from [EdjoFaceSpec] and is animated with the short, frequent
 * motion the face spec asks for: blinking, saccades, breathing, and the state's own tells.
 * Motion stops when the phone asks for reduced motion.
 */
@Composable
fun EdjoRobot(mood: EdjoMood, modifier: Modifier = Modifier, face: EdjoFaceSpec = EdjoFace.current) {
    val pose = rememberFacePose(mood, face)

    Canvas(
        modifier = modifier.graphicsLayer {
            cameraDistance = 16f * density
            rotationX = pose.headTilt * 0.6f
            rotationY = pose.lookX * 40f
        }
    ) {
        val s = size.width / 900f
        scale(s, s, pivot = Offset.Zero) {
            scale(pose.breath, pose.breath, pivot = Offset(450f, 838f)) {
                drawEdjoRobotFrame(pose, pose.spin, face)
            }
        }
    }
}


/**
 * The face's own life, shared by every place the character appears: breathing, blinking,
 * saccades, the state's own tells, and an easing between states. Returns the pose for this frame.
 */
@Composable
internal fun rememberFacePose(mood: EdjoMood, face: EdjoFaceSpec = EdjoFace.current): RobotPose {
    val ctx = LocalContext.current
    val reduceMotion = remember {
        runCatching {
            Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
    // three quiet minutes and the face drifts off; any change wakes it again
    var asleep by remember { mutableStateOf(false) }
    LaunchedEffect(mood) {
        asleep = false
        if (mood == EdjoMood.idle) {
            kotlinx.coroutines.delay(180_000)
            asleep = true
        }
    }
    val shown = if (asleep) EdjoMood.sleep else mood
    var pose by remember { mutableStateOf(poseFor(shown)) }

    if (reduceMotion) {
        LaunchedEffect(shown) { pose = poseFor(shown) }
    } else {
        LaunchedEffect(shown, face) {
            val target = poseFor(shown)
            var cur = pose
            var last = withFrameNanos { it }
            val started = last
            val settle = face.settleMs / 1000f / 3f

            fun gap(range: IntRange): Long = range.first.toLong() + Random.nextLong((range.last - range.first + 1).toLong())
            fun ms(v: Long) = v * 1_000_000L

            var nextBlink = last + ms(gap(face.blinkGapMs))
            var blinkStart = -1L
            var blinkClose = 0L
            var blinkOpen = 0L
            var queuedBlink = false
            var nextSaccade = last + ms(gap(face.saccadeEveryMs))
            var sacStart = last
            var sacDur = 0L
            var sacFromX = cur.lookX
            var sacFromY = cur.lookY
            var sacToX = 0f
            var sacToY = 0f
            var nextMouth = last
            var mouthLevel = 0.5f

            while (true) {
                withFrameNanos { now ->
                    val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.1f)
                    last = now
                    // every field eases toward the state's pose: no jump cuts, no linear moves
                    val k = 1f - exp(-dt / settle)
                    cur = cur.easeTo(target, k)

                    val t = (now - started) / 1_000_000_000f
                    val breath = 1f + face.breathGain * 0.5f *
                        (1f - cos(2f * PI.toFloat() * t / (face.breathMs / 1000f)))

                    // blink: close 120-160 ms, open 90 ms, every 3-7 s, sometimes twice
                    if (blinkStart < 0 && now >= nextBlink) {
                        blinkStart = now
                        blinkClose = ms(gap(face.blinkCloseMs))
                        blinkOpen = ms(face.blinkOpenMs.toLong())
                    }
                    var open = 1f
                    if (blinkStart >= 0) {
                        val e = now - blinkStart
                        open = when {
                            e < blinkClose -> 1f - 0.95f * (e.toFloat() / blinkClose)
                            e < blinkClose + blinkOpen -> 0.05f + 0.95f * ((e - blinkClose).toFloat() / blinkOpen)
                            else -> {
                                blinkStart = -1
                                nextBlink = now + if (queuedBlink) {
                                    queuedBlink = false; ms(120)
                                } else {
                                    if (Random.nextFloat() < face.doubleBlinkChance) queuedBlink = true
                                    ms(gap(face.blinkGapMs))
                                }
                                1f
                            }
                        }
                    }

                    // saccades: a small look every 1.2-3.5 s, moved over 180-260 ms
                    if (now >= nextSaccade) {
                        sacFromX = cur.lookX; sacFromY = cur.lookY
                        sacToX = if (Random.nextFloat() < 0.35f) 0f else (Random.nextFloat() * 2f - 1f) * face.saccadeX
                        sacToY = if (Random.nextFloat() < 0.5f) 0f else (Random.nextFloat() * 2f - 1f) * face.saccadeY
                        sacStart = now
                        sacDur = ms(gap(face.saccadeMoveMs))
                        nextSaccade = now + ms(gap(face.saccadeEveryMs))
                    }
                    val sp = if (sacDur <= 0L) 1f else ((now - sacStart).toFloat() / sacDur).coerceIn(0f, 1f)
                    val eased = sp * sp * (3f - 2f * sp)
                    val lookX = if (sacDur <= 0L) cur.lookX else sacFromX + (sacToX - sacFromX) * eased
                    val lookY = if (sacDur <= 0L) cur.lookY else sacFromY + (sacToY - sacFromY) * eased

                    // talking: the mouth opens on 90-140 ms beats
                    if (target.mouthOpen > 0f && now >= nextMouth) {
                        mouthLevel = 0.35f + Random.nextFloat() * 0.65f
                        nextMouth = now + ms(90L + Random.nextLong(51))
                    }

                    // browsing: the eyes roll left and right at different speeds
                    val browsing = shown == EdjoMood.browsing
                    val split = if (browsing) 0.028f * sin(t * 2.3f) else cur.lookSplit
                    val sweepLookX = if (browsing) 0.02f * sin(t * 1.1f) else lookX
                    val sweepLookY = if (shown == EdjoMood.reading) 0.03f * sin(t * 1.7f) else lookY

                    pose = cur.copy(
                        eyeOpen = cur.eyeOpen * open,
                        lookX = sweepLookX,
                        lookY = sweepLookY,
                        lookSplit = split,
                        spin = (t * 260f) % 360f,
                        mouthOpen = if (target.mouthOpen > 0f) cur.mouthOpen * (0.6f + 0.8f * mouthLevel) else cur.mouthOpen,
                        breath = breath
                    )
                }
            }
        }
    }

    return pose
}

/** Eases every continuous field toward another pose. Shapes switch, values glide. */
private fun RobotPose.easeTo(target: RobotPose, k: Float): RobotPose {
    fun f(a: Float, b: Float) = a + (b - a) * k
    return RobotPose(
        eyes = target.eyes,
        eyeOpen = f(eyeOpen, target.eyeOpen),
        eyeStretch = f(eyeStretch, target.eyeStretch),
        eyeTilt = f(eyeTilt, target.eyeTilt),
        eyeSquare = f(eyeSquare, target.eyeSquare),
        eyeAsym = f(eyeAsym, target.eyeAsym),
        eyeFade = f(eyeFade, target.eyeFade),
        lookX = f(lookX, target.lookX),
        lookY = f(lookY, target.lookY),
        lookSplit = f(lookSplit, target.lookSplit),
        spin = spin,
        mouthOpen = f(mouthOpen, target.mouthOpen),
        mouthLine = f(mouthLine, target.mouthLine),
        smile = f(smile, target.smile),
        glow = f(glow, target.glow),
        screenDim = f(screenDim, target.screenDim),
        headTilt = f(headTilt, target.headTilt),
        armL = f(armL, target.armL),
        armR = f(armR, target.armR),
        legPhase = f(legPhase, target.legPhase),
        antennaGlow = f(antennaGlow, target.antennaGlow),
        bodyBob = f(bodyBob, target.bodyBob),
        breath = breath,
        flash = f(flash, target.flash)
    )
}

private val Ink = Color(0xFF0B0B14)
private val White = Color(0xFFF2F4FF)
private val Violet = Color(0xFF6D4BFF)
private val Cyan = Color(0xFF22D3EE)
private val Gold = Color(0xFFF0C86E)
private const val OUTLINE = 14f
// the face screen on the 900x900 grid, and the square canvas the face spec is measured on
private const val FACE_X = 300f
private const val FACE_Y = 250f
private const val FACE_W = 300f
private const val FACE_H = 250f
private const val FACE_R = 70f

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
            drawCircle(color = Color(0x0CFFFFFF), radius = 150f, center = Offset(330f, 250f))
            drawFace(pose, face, spinnerDeg)
        }
    }
}

/**
 * The face: a dark screen with a vignette, two big eyes and (only when a state asks for it) a
 * small mouth. Nothing else is drawn on the screen.
 */
internal fun DrawScope.drawFace(
    pose: RobotPose,
    face: EdjoFaceSpec,
    spinnerDeg: Float,
    x: Float = FACE_X,
    y: Float = FACE_Y,
    w: Float = FACE_W,
    h: Float = FACE_H,
    r: Float = FACE_R,
    drawScreen: Boolean = true,
    level: Float = 0f,
    mouthAllowed: Boolean = false
) {
    val side = w                                    // the face canvas is square, as in the spec
    val top = y + (h - side) / 2f
    val cx = x + w / 2f

    // the screen itself
    if (drawScreen) {
        drawRoundRect(color = Ink, topLeft = Offset(x - OUTLINE / 2f, y - OUTLINE / 2f),
            size = Size(w + OUTLINE, h + OUTLINE), cornerRadius = CornerRadius(r + OUTLINE / 2f))
        drawRoundRect(
            brush = Brush.radialGradient(
                colors = listOf(face.screen, face.screen, face.vignette),
                center = Offset(cx, top + side / 2f),
                radius = side * 0.78f
            ),
            topLeft = Offset(x, y), size = Size(w, h), cornerRadius = CornerRadius(r)
        )
    }
    if (pose.screenDim > 0f) {
        drawRoundRect(color = Color.Black.copy(alpha = 0.2f * pose.screenDim), topLeft = Offset(x, y),
            size = Size(w, h), cornerRadius = CornerRadius(r))
    }
    if (pose.flash > 0f) {
        drawRoundRect(color = Color.White.copy(alpha = 0.5f * pose.flash), topLeft = Offset(x, y),
            size = Size(w, h), cornerRadius = CornerRadius(r))
    }

    // the voice: while Edjo talks (or hears the user) the eyes swell with the loudness the
    // audio session reports, frame by frame. No level, no swell — nothing moves on a timer.
    val voice = level.coerceIn(0f, 1f)
    val eyeW = face.eyeWidth * side * (1f + 0.10f * voice)
    val eyeH = face.eyeHeight * side * pose.eyeStretch * (1f + 0.22f * voice)
    val gap = face.eyeGap * side
    val eyeCy = top + face.eyeCentreY * side
    val dx = pose.lookX * side
    val dy = pose.lookY * side
    val split = pose.lookSplit * side
    val lcx = cx - gap / 2f - eyeW / 2f + dx + split
    val rcx = cx + gap / 2f + eyeW / 2f + dx - split
    val cy = eyeCy + dy

    // a soft glow behind the eyes, only while a state asks for it or while there is a voice
    if (pose.glow > 0f || voice > 0.04f) {
        val glowAmount = maxOf(pose.glow, voice)
        listOf(lcx, rcx).forEach { ecx ->
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(face.glow.copy(alpha = 0.55f * glowAmount), face.glow.copy(alpha = 0f)),
                    center = Offset(ecx, cy), radius = eyeW * 1.15f
                ),
                radius = eyeW * 1.15f, center = Offset(ecx, cy)
            )
        }
    }

    drawEye(pose, face, lcx, cy, eyeW, eyeH, shrink = 1f - pose.eyeAsym, spinnerDeg, mirror = 1f)
    drawEye(pose, face, rcx, cy, eyeW, eyeH, shrink = 1f, spinnerDeg, mirror = -1f,
        closed = pose.eyes == EyeStyle.WINK)

    // the mouth: only the few states Mido allows, and only if the state itself asks for one
    if (!EdjoLook.SHOW_MOUTH || !mouthAllowed) return
    if (pose.mouthLine > 0.02f && pose.mouthOpen <= 0.02f) {
        // a line, or a curve when the state is sad: still the same colours as the eyes
        val halfW = side * 0.11f
        val mcy = top + face.mouthCentreY * side
        val bend = side * 0.035f * pose.smile
        val p = Path().apply {
            moveTo(cx - halfW, mcy)
            quadraticBezierTo(cx, mcy + bend, cx + halfW, mcy)
        }
        drawPath(
            p,
            face.eyeBottom.copy(alpha = face.mouthAlpha * pose.mouthLine.coerceIn(0f, 1f)),
            style = Stroke(width = side * 0.016f, cap = StrokeCap.Round)
        )
    } else if (pose.mouthOpen > 0.02f) {
        val mw = side * (0.14f + 0.08f * pose.mouthOpen.coerceIn(0f, 1f))
        val mh = side * (0.02f + 0.06f * pose.mouthOpen.coerceIn(0f, 1f))
        val mcy = top + face.mouthCentreY * side
        drawRoundRect(
            color = face.eyeBottom.copy(alpha = face.mouthAlpha),
            topLeft = Offset(cx - mw / 2f, mcy - mh / 2f),
            size = Size(mw, mh),
            cornerRadius = CornerRadius(mw / 2f, mh / 2f)
        )
    }
}

private fun DrawScope.drawEye(
    pose: RobotPose,
    face: EdjoFaceSpec,
    cx: Float,
    cy: Float,
    eyeW: Float,
    eyeH: Float,
    shrink: Float,
    spinnerDeg: Float,
    mirror: Float,
    closed: Boolean = false
) {
    val w = eyeW * shrink.coerceIn(0.35f, 1f)
    val h = eyeH * pose.eyeOpen.coerceIn(0.05f, 1f)
    val top = cy - h / 2f
    val left = cx - w / 2f
    val fade = 1f - 0.55f * pose.eyeFade
    val brush = Brush.verticalGradient(
        colors = listOf(face.eyeTop.copy(alpha = fade), face.eyeBottom.copy(alpha = fade)),
        startY = top, endY = top + h
    )
    val style = if (closed) EyeStyle.LINE else pose.eyes
    // the tilt mirrors per eye, so a sad or annoyed face stays symmetrical
    rotate(pose.eyeTilt * mirror, pivot = Offset(cx, cy)) {
        when (style) {
            EyeStyle.CAPSULE -> {
                // capsule, corners 50% unless the state squares them off
                // EMO's eye is a squircle: corners at 0.30 of the width. A state that asks to
                // square the eye up (angry, upset) pushes the corners toward a capsule instead.
                val radius = w * (face.eyeCorner + (0.5f - face.eyeCorner) * pose.eyeSquare.coerceIn(0f, 1f))
                // soft border, then the eye, then a soft glow around it
                drawRoundRect(color = face.eyeTop.copy(alpha = 0.25f), topLeft = Offset(left - w * face.eyeOutline, top - w * face.eyeOutline),
                    size = Size(w + w * face.eyeOutline * 2f, h + w * face.eyeOutline * 2f),
                    cornerRadius = CornerRadius(radius + w * face.eyeOutline))
                drawRoundRect(brush = brush, topLeft = Offset(left, top), size = Size(w, h),
                    cornerRadius = CornerRadius(radius))
                if (pose.glow > 0.45f) {
                    drawRoundRect(color = Color.White.copy(alpha = 0.5f * face.shine / 0.04f * 0.5f),
                        topLeft = Offset(left + w * 0.18f, top + h * 0.14f),
                        size = Size(w * face.shine * 2f, h * 0.22f),
                        cornerRadius = CornerRadius(w * face.shine, w * face.shine))
                }
            }
            EyeStyle.ARC -> {
                val p = Path().apply {
                    moveTo(left, top + h * 0.75f)
                    quadraticBezierTo(cx, top - h * 0.12f, left + w, top + h * 0.75f)
                }
                drawPath(p, brush, style = Stroke(width = w * 0.22f, cap = StrokeCap.Round))
            }
            EyeStyle.LINE -> {
                // a closed eye is a calm downward arc, ends lower than the middle
                val p = Path().apply {
                    moveTo(left, cy + h * 0.12f)
                    quadraticBezierTo(cx, cy - h * 0.34f, left + w, cy + h * 0.12f)
                }
                drawPath(p, face.eyeTop.copy(alpha = fade), style = Stroke(width = w * 0.20f, cap = StrokeCap.Round))
            }
            EyeStyle.HEART -> heart(cx, cy, w / 88f * 0.9f, face.eyeBottom.copy(alpha = fade))
            EyeStyle.DOT -> {
                val r = w * 0.26f
                val offset = (spinnerDeg / 360f - 0.5f) * w * 0.3f
                drawCircle(brush = brush, radius = r, center = Offset(cx + offset, cy))
            }
            EyeStyle.WINK -> {
                drawRoundRect(brush = brush, topLeft = Offset(left, top), size = Size(w, h),
                    cornerRadius = CornerRadius(w / 2f))
            }
            EyeStyle.SPIN -> {
                // loading: the eye itself becomes a turning arc, like an hourglass being wound
                val r = minOf(w, h) * 0.42f
                val dir = if (mirror > 0f) spinnerDeg else 180f - spinnerDeg
                drawArc(
                    color = face.eyeTop.copy(alpha = fade),
                    startAngle = dir,
                    sweepAngle = 240f,
                    useCenter = false,
                    topLeft = Offset(cx - r, cy - r),
                    size = Size(r * 2f, r * 2f),
                    style = Stroke(width = w * 0.16f, cap = StrokeCap.Round)
                )
                drawCircle(face.eyeBottom.copy(alpha = fade), radius = w * 0.07f, center = Offset(cx, cy))
            }
            EyeStyle.CHECK -> {
                // success: the eye becomes a tick
                val p = Path().apply {
                    moveTo(left, cy + h * 0.05f)
                    lineTo(cx - w * 0.12f, cy + h * 0.38f)
                    lineTo(left + w, cy - h * 0.42f)
                }
                drawPath(p, brush, style = Stroke(width = w * 0.20f, cap = StrokeCap.Round))
            }
            EyeStyle.CROSS -> {
                // failure: the eye becomes a cross
                val p = Path().apply {
                    moveTo(left + w * 0.12f, cy - h * 0.34f)
                    lineTo(left + w * 0.88f, cy + h * 0.34f)
                    moveTo(left + w * 0.88f, cy - h * 0.34f)
                    lineTo(left + w * 0.12f, cy + h * 0.34f)
                }
                drawPath(p, brush, style = Stroke(width = w * 0.18f, cap = StrokeCap.Round))
            }
            EyeStyle.LASER -> {
                val p = Path().apply {
                    moveTo(left - w * 0.2f, cy)
                    lineTo(left + w * 1.2f, cy)
                }
                drawPath(p, face.glow.copy(alpha = 0.5f), style = Stroke(width = w * 0.5f, cap = StrokeCap.Round))
                drawPath(p, Color.White, style = Stroke(width = w * 0.18f, cap = StrokeCap.Round))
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

/**
 * Reads the tone of Edjo's own reply so the face matches what he just said, instead of a random
 * timer. The word lists stay short and obvious on purpose: when nothing matches the face stays
 * calm rather than guessing a mood.
 */
fun moodFromReply(text: String): EdjoMood {
    if (text.isBlank()) return EdjoMood.idle
    val t = text.lowercase()
    fun any(vararg words: String) = words.any { t.contains(it) }

    if (any("معلش", "زعل", "حزين", "للأسف", "خسارة", "sorry", "sad")) return EdjoMood.sad
    if (any("ممنوع", "غلط", "خطأ", "مرفوض", "مش هينفع", "مش مسموح", "angry")) return EdjoMood.angry
    if (any("بحبك", "حبيبي", "قلبي", "أحبك", "love", "وحشتني")) return EdjoMood.love
    if (any("خلص", "اتعمل", "نجحت", "تم بنجاح", "done", "success")) return EdjoMood.done
    if (any("فشل", "معرفتش", "failed", "error")) return EdjoMood.error
    if (any("بفتح الملف", "بقرا", "reading")) return EdjoMood.reading
    if (any("ببحث", "بدور", "browsing")) return EdjoMood.browsing
    if (any("مبروك", "تمام", "جاهز", "great")) return EdjoMood.happy
    return EdjoMood.idle
}
