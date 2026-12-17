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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

/**
 * The eyes at one moment of the splash, as plain numbers.
 *
 * Everything the splash draws comes from this, so the phases can be checked on the JVM without a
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
    /** The joyful shake, in eye widths, left and right of centre. */
    val dx: Float,
    /** A small hop up, in eye widths. */
    val dy: Float,
)

object EdjoSplashTiming {
    /** The eyes arrive and settle. */
    const val SETTLE_END = 320
    /** Shut and open again, once. */
    const val BLINK_START = 470
    const val BLINK_END = 610
    /** The squint and the shake that says it is glad to see you. */
    const val HAPPY_START = 640
    const val HAPPY_END = 1_180
    /** The whole thing. Never longer than this unless the app is still not ready. */
    const val TOTAL = 1_500
}

/** Ease-out, the way something arrives rather than slides. */
private fun ease(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return 1f - (1f - x) * (1f - x)
}

/** 0 at the ends, 1 in the middle. */
private fun pulse(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return if (x < 0.5f) x * 2f else (1f - x) * 2f
}

/** What the splash looks like at [atMs], for any moment of the animation. */
fun splashEyesAt(atMs: Int): SplashEyes {
    val t = atMs.coerceAtLeast(0)

    // 1. settle in
    if (t < EdjoSplashTiming.SETTLE_END) {
        val k = ease(t.toFloat() / EdjoSplashTiming.SETTLE_END)
        return SplashEyes(alpha = k, scale = 0.82f + 0.18f * k, eyeHeight = 1f, corner = 0.30f, dx = 0f, dy = 0f)
    }

    // 2. a blink: shut fast, open a little slower
    if (t < EdjoSplashTiming.BLINK_END) {
        val k = if (t < EdjoSplashTiming.BLINK_START) {
            0f
        } else {
            val p = (t - EdjoSplashTiming.BLINK_START).toFloat() /
                (EdjoSplashTiming.BLINK_END - EdjoSplashTiming.BLINK_START)
            // shut in the first 40% of the blink, open over the rest
            if (p < 0.4f) ease(p / 0.4f) else 1f - ease((p - 0.4f) / 0.6f)
        }
        return SplashEyes(alpha = 1f, scale = 1f, eyeHeight = 1f - 0.94f * k, corner = 0.30f, dx = 0f, dy = 0f)
    }

    // 3. the happy squint, with a small fast shake that dies away
    if (t < EdjoSplashTiming.HAPPY_END) {
        val p = (t - EdjoSplashTiming.HAPPY_START).toFloat() /
            (EdjoSplashTiming.HAPPY_END - EdjoSplashTiming.HAPPY_START)
        val k = ease(p)
        val decay = 1f - p * 0.55f
        // three bounces across the happy window, so it reads as joy and not as a glitch
        val shake = sin(p * 3f * 2f * PI.toFloat()) * decay
        return SplashEyes(
            alpha = 1f,
            scale = 1f,
            eyeHeight = 1f - 0.28f * k,
            corner = 0.30f + 0.14f * k,
            dx = 0.035f * shake,
            dy = -0.05f * k,
        )
    }

    // 4. hold the happy face until the app is ready
    return SplashEyes(alpha = 1f, scale = 1f, eyeHeight = 0.72f, corner = 0.44f, dx = 0f, dy = -0.05f)
}

/**
 * The loading screen: Edjo's eyes on black, arriving, blinking, then squinting and shaking with
 * joy while the app actually starts behind it.
 *
 * [freezeAtMs] stops the clock at that moment and never reports done, which is how the device tests
 * photograph the settle, the blink and the shake.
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
    val eye = side * 0.28f * eyes.scale
    if (eye <= 0f) return
    val gap = eye * 0.44f
    val w = eye
    val h = (eye * eyes.eyeHeight).coerceAtLeast(eye * 0.05f)
    val corner = eye * eyes.corner
    val cx = size.width / 2f + eyes.dx * eye
    val cy = size.height / 2f + eyes.dy * eye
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
