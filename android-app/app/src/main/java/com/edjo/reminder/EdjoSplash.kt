package com.edjo.reminder

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The eyes at one moment of the splash, as plain numbers.
 *
 * Everything the splash draws comes from this, so the beats can be checked on the JVM without a
 * screen, and a test can freeze the splash at a moment and photograph it.
 */
data class SplashEyes(
    /** 0 = not there yet, 1 = fully drawn. */
    val alpha: Float,
    /** 0.82 on arrival, 1 once settled. */
    val scale: Float,
    /** 1 = open, 0.06 = shut for the blink, 0.72 = the happy squint. */
    val eyeHeight: Float,
    /** Corner as a share of the eye's side: 0.30 is the launcher icon's corner, higher is rounder. */
    val corner: Float,
    /** A sideways nudge of the whole pair, in eye widths: the joyful shake. */
    val dx: Float,
    /** A vertical offset in eye widths: negative is up. */
    val dy: Float,
    /** Where the pair is looking, in eye widths: positive is right. */
    val look: Float,
    /** Squash and stretch: above 1 is taller and narrower, below 1 is shorter and wider. */
    val stretch: Float,
)

object EdjoSplashTiming {
    /** The eyes arrive and settle. */
    const val SETTLE_END = 260
    /** One blink, early, so it reads as a face and not as an animation loop. */
    const val BLINK_START = 420
    const val BLINK_END = 560
    /** It looks right, then left, then back to the middle. A look, not a wobble. */
    const val LOOK_RIGHT_START = 600
    const val LOOK_RIGHT_END = 780
    const val LOOK_LEFT_START = 880
    const val LOOK_LEFT_END = 1_060
    const val LOOK_CENTER_START = 1_140
    const val LOOK_CENTER_END = 1_240
    /** Glad to see you. */
    const val HAPPY_START = 1_240
    const val HAPPY_END = 1_440
    /** A small hop: squash, jump, land, settle. */
    const val HOP_START = 1_440
    const val HOP_END = 1_840
    /** Where the hop leaves the eyes: the hop's own units, see [splashEyesAt]. */
    const val HOP_HEIGHT = 0.30f
    /** The whole thing. Never longer than this unless the app is still not ready. */
    const val TOTAL = 2_200
}

/** Ease-out, the way something arrives rather than slides. */
private fun ease(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return 1f - (1f - x) * (1f - x)
}

/** Ease-in-out, for a move that starts and stops gently. */
private fun smooth(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

private fun lerp(from: Float, to: Float, k: Float) = from + (to - from) * k.coerceIn(0f, 1f)

private fun progress(ms: Int, start: Int, end: Int): Float =
    if (ms <= start) 0f else if (ms >= end) 1f else (ms - start).toFloat() / (end - start).toFloat()

private fun openEyes(alpha: Float = 1f, scale: Float = 1f) =
    SplashEyes(alpha, scale, eyeHeight = 1f, corner = 0.30f, dx = 0f, dy = 0f, look = 0f, stretch = 1f)

/** What the splash looks like at [atMs], for any moment of the animation. */
fun splashEyesAt(atMs: Int): SplashEyes {
    val t = atMs.coerceAtLeast(0)

    // 1. it arrives and settles
    if (t < EdjoSplashTiming.SETTLE_END) {
        val k = ease(t.toFloat() / EdjoSplashTiming.SETTLE_END)
        return openEyes(alpha = k, scale = 0.82f + 0.18f * k)
    }

    // 2. a blink: shut fast, open a little slower
    if (t < EdjoSplashTiming.BLINK_END) {
        val p = progress(t, EdjoSplashTiming.BLINK_START, EdjoSplashTiming.BLINK_END)
        val shut = if (p < 0.4f) ease(p / 0.4f) else 1f - ease((p - 0.4f) / 0.6f)
        return openEyes().copy(eyeHeight = 1f - 0.94f * shut)
    }

    // 3. it looks right, then left, then back to the middle
    if (t < EdjoSplashTiming.LOOK_CENTER_END) {
        val look = when {
            t < EdjoSplashTiming.LOOK_RIGHT_START -> 0f
            t < EdjoSplashTiming.LOOK_RIGHT_END ->
                lerp(0f, 0.34f, smooth(progress(t, EdjoSplashTiming.LOOK_RIGHT_START, EdjoSplashTiming.LOOK_RIGHT_END)))
            t < EdjoSplashTiming.LOOK_LEFT_START -> 0.34f
            t < EdjoSplashTiming.LOOK_LEFT_END ->
                lerp(0.34f, -0.34f, smooth(progress(t, EdjoSplashTiming.LOOK_LEFT_START, EdjoSplashTiming.LOOK_LEFT_END)))
            t < EdjoSplashTiming.LOOK_CENTER_START -> -0.34f
            else ->
                lerp(-0.34f, 0f, smooth(progress(t, EdjoSplashTiming.LOOK_CENTER_START, EdjoSplashTiming.LOOK_CENTER_END)))
        }
        return openEyes().copy(look = look)
    }

    // 4. glad to see you: the eyes narrow and get rounder
    if (t < EdjoSplashTiming.HAPPY_END) {
        val k = ease(progress(t, EdjoSplashTiming.HAPPY_START, EdjoSplashTiming.HAPPY_END))
        return openEyes().copy(eyeHeight = lerp(1f, 0.72f, k), corner = lerp(0.30f, 0.44f, k), dy = -0.05f * k)
    }

    // 5. the hop: squash, jump with a stretch, land, settle — then hold the happy face
    if (t < EdjoSplashTiming.HOP_END) {
        val p = progress(t, EdjoSplashTiming.HOP_START, EdjoSplashTiming.HOP_END)
        val crouch = smooth((p / 0.18f).coerceAtMost(1f))
        val air = if (p < 0.18f) 0f else if (p < 0.62f) (p - 0.18f) / 0.44f else (1f - p) / 0.38f
        val height = EdjoSplashTiming.HOP_HEIGHT * (1f - (2f * air - 1f) * (2f * air - 1f))
        // stretch on the way up and down, squash on the crouch and on the landing
        val stretch = when {
            p < 0.18f -> lerp(1f, 0.88f, crouch)
            p < 0.30f -> lerp(0.88f, 1.10f, smooth((p - 0.18f) / 0.12f))
            p < 0.50f -> 1.10f
            p < 0.64f -> lerp(1.10f, 0.90f, smooth((p - 0.50f) / 0.14f))
            else -> lerp(0.90f, 1f, smooth((p - 0.64f) / 0.36f))
        }
        return SplashEyes(
            alpha = 1f,
            scale = 1f,
            eyeHeight = 0.72f,
            corner = 0.44f,
            dx = 0f,
            dy = -height,
            look = 0f,
            stretch = stretch,
        )
    }

    // 6. the happy face, held until the app is ready
    return SplashEyes(
        alpha = 1f,
        scale = 1f,
        eyeHeight = 0.72f,
        corner = 0.44f,
        dx = 0f,
        dy = 0f,
        look = 0f,
        stretch = 1f,
    )
}

/**
 * The loading screen: Edjo's eyes on black, arriving, blinking, looking around, going happy and
 * hopping while the app actually starts behind it.
 *
 * [freezeAtMs] stops the clock at that moment and never reports done, which is how the device tests
 * photograph each beat.
 */
@Composable
fun EdjoSplash(
    modifier: Modifier = Modifier,
    freezeAtMs: Int? = null,
    onDone: () -> Unit = {},
) {
    var elapsed by remember { mutableIntStateOf(freezeAtMs ?: 0) }
    LaunchedEffect(freezeAtMs) {
        if (freezeAtMs != null) return@LaunchedEffect
        var start = 0L
        withFrameNanos { start = it }
        while (true) {
            var now = 0L
            withFrameNanos { now = it }
            elapsed = ((now - start) / 1_000_000L).toInt()
            if (elapsed >= EdjoSplashTiming.TOTAL) break
        }
        onDone()
    }
    val eyes = splashEyesAt(elapsed)
    Box(modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) { drawSplashEyes(eyes) }
    }
}

/** The two eyes, at the launcher icon's proportions: gap 0.44 of the eye, corner 0.30 of it. */
internal fun DrawScope.drawSplashEyes(eyes: SplashEyes) {
    val side = min(size.width, size.height)
    val base = side * 0.28f * eyes.scale
    if (base <= 0f) return
    val stretch = eyes.stretch.coerceIn(0.6f, 1.6f)
    val w = base / sqrt(stretch)
    val h = (base * eyes.eyeHeight * stretch).coerceAtLeast(base * 0.04f)
    val gap = base * 0.44f
    val corner = base * eyes.corner
    val cx = size.width / 2f + (eyes.dx + eyes.look) * base
    val cy = size.height / 2f + eyes.dy * base
    val lcx = cx - gap / 2f - w / 2f
    val rcx = cx + gap / 2f + w / 2f
    val color = Color(0xFF20FAFD).copy(alpha = eyes.alpha.coerceIn(0f, 1f))
    listOf(lcx, rcx).forEach { x ->
        drawRoundRect(
            color = color,
            topLeft = Offset(x - w / 2f, cy - h / 2f),
            size = Size(w, h),
            cornerRadius = CornerRadius(corner.coerceAtMost(min(w, h) / 2f)),
        )
    }
}
