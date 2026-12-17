package com.edjo.reminder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * The splash's beats, checked as numbers. No screen needed: the drawing takes every value from
 * [splashEyesAt], so what a device shows is what these assertions describe.
 */
class SplashTimingTest {

    private val blinkShut = EdjoSplashTiming.BLINK_START +
        ((EdjoSplashTiming.BLINK_END - EdjoSplashTiming.BLINK_START) * 0.4f).toInt()

    // the moment each look is held, where the gaze has actually arrived
    private val lookRight = EdjoSplashTiming.LOOK_RIGHT_END + 20
    private val lookLeft = EdjoSplashTiming.LOOK_LEFT_END + 20
    private val hopPeak = EdjoSplashTiming.HOP_START +
        ((EdjoSplashTiming.HOP_END - EdjoSplashTiming.HOP_START) * 0.40f).toInt()

    @Test
    fun itStartsInvisibleAndSettlesAtFullSize() {
        assertEquals("the first frame is empty", 0f, splashEyesAt(0).alpha, 0.001f)
        assertTrue("it arrives smaller than it settles", splashEyesAt(0).scale < 0.85f)
        val settled = splashEyesAt(EdjoSplashTiming.SETTLE_END)
        assertEquals("fully drawn once settled", 1f, settled.alpha, 0.001f)
        assertEquals("and at its full size", 1f, settled.scale, 0.001f)
        assertEquals("eyes open", 1f, settled.eyeHeight, 0.001f)
        assertEquals("with the launcher icon's corner", 0.30f, settled.corner, 0.001f)
        assertEquals("looking straight ahead", 0f, settled.look, 0.001f)
    }

    @Test
    fun itBlinksOnceAndComesBackOpen() {
        assertEquals("open just before the blink", 1f, splashEyesAt(EdjoSplashTiming.BLINK_START - 10).eyeHeight, 0.001f)
        assertTrue("shut at the bottom of the blink (was ${splashEyesAt(blinkShut).eyeHeight})", splashEyesAt(blinkShut).eyeHeight < 0.1f)
        assertEquals("open again after it", 1f, splashEyesAt(EdjoSplashTiming.BLINK_END).eyeHeight, 0.001f)
    }

    @Test
    fun itLooksRightThenLeftThenBack() {
        val right = splashEyesAt(lookRight).look
        val left = splashEyesAt(lookLeft).look
        assertTrue("it looks right first (was $right)", right > 0.25f)
        assertTrue("then left (was $left)", left < -0.25f)
        assertEquals("and comes back to the middle", 0f, splashEyesAt(EdjoSplashTiming.LOOK_CENTER_END).look, 0.001f)

        // a look, not a wobble: the gaze arrives and then stays put for a beat
        assertEquals("it holds the right look", right, splashEyesAt(EdjoSplashTiming.LOOK_LEFT_START - 5).look, 0.02f)
        assertEquals("it holds the left look", left, splashEyesAt(EdjoSplashTiming.LOOK_CENTER_START - 5).look, 0.02f)
        assertTrue(
            "each look is held long enough to read (${EdjoSplashTiming.LOOK_LEFT_START - EdjoSplashTiming.LOOK_RIGHT_END} ms)",
            EdjoSplashTiming.LOOK_LEFT_START - EdjoSplashTiming.LOOK_RIGHT_END >= 80
        )
        assertTrue(
            "and so is the left one (${EdjoSplashTiming.LOOK_CENTER_START - EdjoSplashTiming.LOOK_LEFT_END} ms)",
            EdjoSplashTiming.LOOK_CENTER_START - EdjoSplashTiming.LOOK_LEFT_END >= 80
        )
        // and the eyes stay open while it looks
        assertEquals("eyes open while looking", 1f, splashEyesAt(lookRight).eyeHeight, 0.001f)
    }

    @Test
    fun itGetsHappy() {
        val squint = splashEyesAt(EdjoSplashTiming.HAPPY_END - 20)
        assertTrue("the eyes narrow into a happy squint (was ${squint.eyeHeight})", squint.eyeHeight < 0.8f)
        assertTrue("and get rounder", squint.corner > 0.30f)
        assertTrue("it lifts a little", squint.dy < 0f)
        assertEquals("looking straight ahead again", 0f, squint.look, 0.001f)
    }

    @Test
    fun itHopsWithSquashAndStretch() {
        val peak = splashEyesAt(hopPeak)
        assertTrue("it leaves the ground (was ${peak.dy})", peak.dy < -0.2f)
        assertTrue("stretched in the air (was ${peak.stretch})", peak.stretch > 1.02f)

        // the crouch before the jump is shorter and wider than the resting eye
        val crouch = EdjoSplashTiming.HOP_START + 40
        assertTrue("it crouches before jumping (was ${splashEyesAt(crouch).stretch})", splashEyesAt(crouch).stretch < 0.95f)

        // and it lands back on the ground, centred
        val landed = splashEyesAt(EdjoSplashTiming.HOP_END)
        assertEquals("back on the ground", 0f, landed.dy, 0.02f)
        assertEquals("centred", 0f, landed.dx, 0.001f)
        assertEquals("and back to its own shape", 1f, landed.stretch, 0.02f)
    }

    @Test
    fun itNeverRunsPastItsBudget() {
        assertTrue("the whole splash fits in 2.5 s (was ${EdjoSplashTiming.TOTAL} ms)", EdjoSplashTiming.TOTAL <= 2_500)
        assertTrue("and is long enough to read (was ${EdjoSplashTiming.TOTAL} ms)", EdjoSplashTiming.TOTAL >= 1_800)
        val held = splashEyesAt(EdjoSplashTiming.TOTAL + 5_000)
        assertEquals("after the animation it simply holds the happy face", 0.72f, held.eyeHeight, 0.001f)
        assertEquals("centred again", 0f, held.dx, 0.001f)
        assertEquals("not stretched", 1f, held.stretch, 0.001f)
    }

    @Test
    fun theEyesKeepTheLauncherIconsShape() {
        val e = splashEyesAt(EdjoSplashTiming.SETTLE_END)
        assertEquals("corner stays at the icon's 0.30 while open", 0.30f, e.corner, 0.001f)
        assertTrue(
            "a squint rounds the corner but never becomes a circle",
            splashEyesAt(EdjoSplashTiming.HAPPY_END - 10).corner < 0.5f
        )
    }

    @Test
    fun itStaysCuteRatherThanBusy() {
        // the whole timeline has a handful of beats, and the eyes are open and still most of the time
        var moving = 0
        var samples = 0
        var last = splashEyesAt(0)
        for (ms in 0..EdjoSplashTiming.TOTAL step 10) {
            val e = splashEyesAt(ms)
            samples++
            if (abs(e.look - last.look) > 0.002f || abs(e.dy - last.dy) > 0.002f || abs(e.eyeHeight - last.eyeHeight) > 0.004f) {
                moving++
            }
            last = e
        }
        val share = moving.toFloat() / samples
        assertTrue("not everything moves at once, every frame (moving $share of the time)", share < 0.85f)
    }
}
