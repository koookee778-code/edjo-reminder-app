package com.edjo.reminder

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream

/**
 * The loading screen on a real device: the eyes arriving, the blink, the look right and left, the
 * happy squint, the hop, and the hand-off into the app. Each moment is frozen by the app's own test hook, photographed, and the
 * pixels are checked, so a splash that never draws cannot pass.
 */
@RunWith(AndroidJUnit4::class)
class SplashFramesTest {
    private val ctx: Context
        get() = ApplicationProvider.getApplicationContext()

    private val instrument
        get() = InstrumentationRegistry.getInstrumentation()

    @Before
    fun prepare() {
        instrument.uiAutomation.executeShellCommand("svc power stayon true").close()
        instrument.uiAutomation.executeShellCommand("settings put global hide_error_dialogs 1").close()
        instrument.uiAutomation.executeShellCommand("input keyevent KEYCODE_WAKEUP").close()
        instrument.uiAutomation.executeShellCommand("wm dismiss-keyguard").close()
        Thread.sleep(400)
        Prefs.setPin(ctx, null)
        Prefs.setPinSuggestionPending(ctx, false)
        Prefs.setPermissionsGatePassed(ctx, true)
        Prefs.savePairing(ctx, "http://127.0.0.1:9", "test-token", "إدجو")
    }

    private fun launch(beat: String, freezeAtMs: Int?) {
        val intent = Intent(ctx, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            putExtra("test_gate_passed", true)
            if (freezeAtMs != null) putExtra("splash_freeze_ms", freezeAtMs)
        }
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            assertTrue("the activity did not reach RESUMED", scenario.state == Lifecycle.State.RESUMED)
            Thread.sleep(if (freezeAtMs != null) 1_200 else 2_600)
            val shot = instrument.uiAutomation.takeScreenshot()
            assertNotNull("the device returned no frame", shot)
            val bmp: Bitmap = shot!!
            save(bmp, "splash-$beat")
            check(bmp, freezeAtMs)
        }
    }

    /** Cyan pixels on the upper two thirds, which is where the eyes sit. */
    private fun cyanCount(bmp: Bitmap): Int {
        var n = 0
        var y = 0
        val end = (bmp.height * 0.66).toInt()
        while (y < end) {
            var x = 0
            while (x < bmp.width) {
                val c = bmp.getPixel(x, y)
                val r = Color.red(c); val g = Color.green(c); val b = Color.blue(c)
                if (g >= 120 && b >= 120 && g - r >= 40 && b - r >= 40) n++
                x += 3
            }
            y += 3
        }
        return n
    }

    private fun isMostlyBlack(bmp: Bitmap): Boolean {
        var dark = 0
        var total = 0
        var y = 0
        while (y < bmp.height) {
            var x = 0
            while (x < bmp.width) {
                val c = bmp.getPixel(x, y)
                if (Color.red(c) + Color.green(c) + Color.blue(c) < 40) dark++
                total++
                x += 8
            }
            y += 8
        }
        return dark.toDouble() / total > 0.80
    }

    private fun check(bmp: Bitmap, freezeAtMs: Int?) {
        if (freezeAtMs != null) {
            assertTrue("the splash ground is not black", isMostlyBlack(bmp))
            val cyan = cyanCount(bmp)
            assertTrue("no cyan eyes on the splash (counted $cyan)", cyan > 1_000)
        } else {
            // after the hand-off the app itself is on screen, which is the home tab with its cards
            assertTrue("the app did not take over after the splash", !isMostlyBlack(bmp))
        }
    }

    /** Hands the frame to MediaStore so the CI job can pull it after the run. */
    private fun save(bmp: Bitmap, name: String) {
        val png = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, png)
        val bytes = png.toByteArray()
        runCatching {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@runCatching
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, "edjo-$name.png")
                put(MediaStore.Downloads.MIME_TYPE, "image/png")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (uri != null) ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
        }
    }

    @Test
    fun theEyesArriveAndSettle() = launch("1-settle", EdjoSplashTiming.SETTLE_END)

    @Test
    fun theEyesBlink() = launch(
        "2-blink",
        // the moment the eyes are actually shut, not halfway through the blink
        EdjoSplashTiming.BLINK_START +
            ((EdjoSplashTiming.BLINK_END - EdjoSplashTiming.BLINK_START) * 0.4f).toInt()
    )

    @Test
    fun theEyesLookRight() = launch("3-look-right", EdjoSplashTiming.LOOK_RIGHT_END + 20)

    @Test
    fun theEyesLookLeft() = launch("4-look-left", EdjoSplashTiming.LOOK_LEFT_END + 20)

    @Test
    fun theEyesGoHappy() = launch("5-happy", EdjoSplashTiming.HAPPY_END - 30)

    @Test
    fun theEyesHop() = launch(
        "6-hop",
        EdjoSplashTiming.HOP_START +
            ((EdjoSplashTiming.HOP_END - EdjoSplashTiming.HOP_START) * 0.40f).toInt()
    )

    @Test
    fun theSplashHandsOffToTheApp() = launch("7-handoff", null)
}
