package com.edjo.reminder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The splash's phases, checked as numbers. No screen needed: the drawing takes every value from
 * [splashEyesAt], so what a device shows is what these assertions describe.
 */
class SplashTimingTest {

    @Test
    fun itStartsInvisibleAndSettlesAtFullSize() {
        assertEquals("the first frame is empty", 0f, splashEyesAt(0).alpha, 0.001f)
        assertTrue("it arrives smaller than it settles", splashEyesAt(0).scale < 0.85f)
        val settled = splashEyesAt(EdjoSplashTiming.SETTLE_END)
        assertEquals("fully drawn once settled", 1f, settled.alpha, 0.001f)
        assertEquals("and at its full size", 1f, settled.scale, 0.001f)
        assertEquals("eyes open", 1f, settled.eyeHeight, 0.001f)
        assertEquals("with the launcher icon's corner", 0.30f, settled.corner, 0.001f)
    }

    @Test
    fun itBlinksOnceAndComesBackOpen() {
        val beforeBlink = splashEyesAt(EdjoSplashTiming.BLINK_START - 10)
        assertEquals("open just before the blink", 1f, beforeBlink.eyeHeight, 0.001f)
        // the eyes shut 40% of the way through the blink, then open over the rest of it
        val shut = EdjoSplashTiming.BLINK_START +
            ((EdjoSplashTiming.BLINK_END - EdjoSplashTiming.BLINK_START) * 0.4f).toInt()
        assertTrue("shut at the bottom of the blink (was ${splashEyesAt(shut).eyeHeight})", splashEyesAt(shut).eyeHeight < 0.1f)
        val mid = (EdjoSplashTiming.BLINK_START + EdjoSplashTiming.BLINK_END) / 2
        assertTrue("still closing or opening halfway (was ${splashEyesAt(mid).eyeHeight})", splashEyesAt(mid).eyeHeight < 0.5f)
        assertEquals("open again after it", 1f, splashEyesAt(EdjoSplashTiming.BLINK_END).eyeHeight, 0.001f)
    }

    @Test
    fun itSquintsAndShakesWithJoy() {
        val squint = splashEyesAt(EdjoSplashTiming.HAPPY_END - 20)
        assertTrue("the eyes narrow into a happy squint (was ${squint.eyeHeight})", squint.eyeHeight < 0.8f)
        assertTrue("and get rounder", squint.corner > 0.30f)
        assertTrue("it lifts a little", squint.dy < 0f)

        // the shake has to actually move: both directions, more than once, inside the happy window
        val samples = (EdjoSplashTiming.HAPPY_START..EdjoSplashTiming.HAPPY_END step 10)
            .map { splashEyesAt(it).dx }
        assertTrue("it shakes left", samples.any { it < -0.01f })
        assertTrue("and right", samples.any { it > 0.01f })
        var crossings = 0
        for (i in 1 until samples.size) {
            if (samples[i - 1] <= 0f && samples[i] > 0f) crossings++
            if (samples[i - 1] >= 0f && samples[i] < 0f) crossings++
        }
        assertTrue("more than one bounce, so it reads as joy and not as a glitch (was $crossings)", crossings >= 3)
        assertTrue("the shake stays small (was ${samples.maxOf { kotlin.math.abs(it) }})", samples.maxOf { kotlin.math.abs(it) } <= 0.05f)
    }

    @Test
    fun itNeverRunsPastItsBudget() {
        assertTrue("the whole splash fits in 1.8 s (was ${EdjoSplashTiming.TOTAL} ms)", EdjoSplashTiming.TOTAL <= 1_800)
        assertTrue("and is long enough to read (was ${EdjoSplashTiming.TOTAL} ms)", EdjoSplashTiming.TOTAL >= 1_200)
        val held = splashEyesAt(EdjoSplashTiming.TOTAL + 5_000)
        assertEquals("after the animation it simply holds the happy face", 0.72f, held.eyeHeight, 0.001f)
        assertEquals("centred again", 0f, held.dx, 0.001f)
    }

    @Test
    fun theEyesKeepTheLauncherIconsShape() {
        // gap 0.44 of the eye and corner 0.30 of it, as in ic_launcher_foreground
        val e = splashEyesAt(EdjoSplashTiming.SETTLE_END)
        assertEquals("corner stays at the icon's 0.30 while open", 0.30f, e.corner, 0.001f)
        assertTrue("a squint rounds the corner but never becomes a circle", splashEyesAt(EdjoSplashTiming.HAPPY_END - 10).corner < 0.5f)
    }
}
