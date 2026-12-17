package com.edjo.reminder

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * Runs on the Android 14 emulator in CI, not on the JVM. It proves the screens really draw on a
 * device: each tab is opened, the real frame is captured, and the pixels are checked (a screen
 * that came up blank or black fails here). The captures are written to the app's external files
 * directory so the CI job can pull them as evidence.
 */
@RunWith(AndroidJUnit4::class)
class DeviceScreensTest {
    private val ctx: Context
        get() = ApplicationProvider.getApplicationContext()

    private val instrument
        get() = InstrumentationRegistry.getInstrumentation()

    @Before
    fun prepare() {
        // The emulator boots locked; a locked device never gives an activity window focus.
        instrument.uiAutomation.executeShellCommand("svc power stayon true").close()
        // The emulator's launcher sometimes ANRs and its dialog lands on top of the app, dimming it and
        // putting its own blue icons in the frame. Error dialogs are suppressed for the whole run.
        instrument.uiAutomation.executeShellCommand("settings put global hide_error_dialogs 1").close()
        instrument.uiAutomation.executeShellCommand("input keyevent KEYCODE_WAKEUP").close()
        instrument.uiAutomation.executeShellCommand("wm dismiss-keyguard").close()
        instrument.uiAutomation.executeShellCommand("input keyevent 82").close()
        Thread.sleep(500)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrument.uiAutomation
                .executeShellCommand("pm grant " + ctx.packageName + " android.permission.POST_NOTIFICATIONS")
                .close()
        }
        instrument.uiAutomation
            .executeShellCommand("pm grant " + ctx.packageName + " android.permission.RECORD_AUDIO")
            .close()
        instrument.uiAutomation
            .executeShellCommand("appops set " + ctx.packageName + " SYSTEM_ALERT_WINDOW allow")
            .close()
        Prefs.setPin(ctx, null)
        // The app suggests a PIN after a payment was approved without one, and that card covers the
        // middle of the chat screen. These tests are about the screens themselves, so the suggestion
        // is cleared; the PIN gate has its own tests.
        Prefs.setPinSuggestionPending(ctx, false)
        Prefs.setPermissionsGatePassed(ctx, true)
        // without a pairing the app shows the pairing screen, whose cyan button looks like an eye
        Prefs.savePairing(ctx, "http://127.0.0.1:9", "test-token", "إدجو")
    }

    /**
     * The app's own files directory. `adb shell run-as <pkg> cat files/screens/x.png` can read it,
     * which is how CI gets the frames out; the external files dir cannot be reached that way.
     */
    private fun outDir(): File = File(ctx.filesDir, "screens").apply { mkdirs() }

    /** The frame as the device really shows it, after letting Compose settle. */
    private fun capture(name: String): Bitmap {
        Thread.sleep(2_500)
        val bmp = instrument.uiAutomation.takeScreenshot()
        assertNotNull("the device returned no frame for $name", bmp)
        val png = java.io.ByteArrayOutputStream()
        bmp!!.compress(Bitmap.CompressFormat.PNG, 100, png)
        val bytes = png.toByteArray()
        FileOutputStream(File(outDir(), "$name.png")).use { it.write(bytes) }
        // Gradle uninstalls the app when the run ends, which takes the app's own folders with it, and
        // an app uid cannot write into /sdcard directly on API 34. MediaStore is the route that
        // survives: the frame lands in Downloads, where the CI job pulls it after the run.
        runCatching {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@runCatching
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Downloads.DISPLAY_NAME, "edjo-$name.png")
                put(android.provider.MediaStore.Downloads.MIME_TYPE, "image/png")
                put(android.provider.MediaStore.Downloads.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = ctx.contentResolver.insert(
                android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values
            )
            if (uri != null) {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            }
        }
        return bmp!!
    }

    private fun nonBlackRatio(bmp: Bitmap): Double {
        var lit = 0
        var total = 0
        var y = 0
        while (y < bmp.height) {
            var x = 0
            while (x < bmp.width) {
                val c = bmp.getPixel(x, y)
                if (Color.red(c) + Color.green(c) + Color.blue(c) > 36) lit++
                total++
                x += 4
            }
            y += 4
        }
        return if (total == 0) 0.0 else lit.toDouble() / total
    }

    /**
     * Edjo's cyan, as it survives a real frame: the eyes are drawn onto the screen and the frame
     * is composited, so the exact value can move a little. This asks for a pixel that is clearly
     * cyan (bright green and blue, low red) rather than one exact triple.
     */
    private fun hasCyan(bmp: Bitmap, fromFraction: Double = 0.0, toFraction: Double = 1.0): Boolean {
        var y = (bmp.height * fromFraction).toInt()
        val end = (bmp.height * toFraction).toInt()
        while (y < end) {
            var x = 0
            while (x < bmp.width) {
                val c = bmp.getPixel(x, y)
                val r = Color.red(c)
                val g = Color.green(c)
                val b = Color.blue(c)
                // cyan by hue, not by one exact triple: bright green and blue, red clearly behind
                if (g >= 120 && b >= 120 && g - r >= 40 && b - r >= 40) return true
                x += 2
            }
            y += 2
        }
        return false
    }

    /** How many cyan pixels the band holds, in the app's own rendering. */
    private fun countCyan(bmp: Bitmap, fromFraction: Double, toFraction: Double): Int {
        var n = 0
        var y = (bmp.height * fromFraction).toInt()
        val end = (bmp.height * toFraction).toInt()
        while (y < end) {
            var x = 0
            while (x < bmp.width) {
                val c = bmp.getPixel(x, y)
                val r = Color.red(c)
                val g = Color.green(c)
                val b = Color.blue(c)
                if (g >= 120 && b >= 120 && g - r >= 40 && b - r >= 40) n++
                x += 2
            }
            y += 2
        }
        return n
    }

    /** What the face band actually contains, so a red run says something useful. */
    private fun describeFaceArea(bmp: Bitmap, fromFraction: Double, toFraction: Double): String {
        var brightest = 0
        var cyanish = 0
        var lit = 0
        var sample: String? = null
        var y = (bmp.height * fromFraction).toInt()
        val end = (bmp.height * toFraction).toInt()
        while (y < end) {
            var x = 0
            while (x < bmp.width) {
                val c = bmp.getPixel(x, y)
                val r = Color.red(c)
                val g = Color.green(c)
                val b = Color.blue(c)
                if (r + g + b > brightest) brightest = r + g + b
                if (g > 140 && b > 140) cyanish++
                if (g >= 120 && b >= 120 && g - r >= 40 && b - r >= 40 && sample == null) {
                    sample = String.format("#%02X%02X%02X", r, g, b)
                }
                if (r + g + b > 60) lit++
                x += 2
            }
            y += 2
        }
        return "band ${(fromFraction * 100).toInt()}%-${(toFraction * 100).toInt()}%: lit=$lit cyan-ish=$cyanish sample=$sample brightestSum=$brightest size=${bmp.width}x${bmp.height}"
    }

    private fun openTab(tab: String?, name: String): Bitmap {
        val intent = Intent(ctx, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra("test_gate_passed", true)
            if (tab != null) putExtra("tab", tab)
        }
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            assertEquals("$name did not reach RESUMED", Lifecycle.State.RESUMED, scenario.state)
            return capture(name)
        }
    }

    @Test
    fun theHomeScreenDrawsOnADevice() {
        val bmp = openTab(null, "01-home")
        assertTrue("the home screen came up blank (lit pixels: " + nonBlackRatio(bmp) + ")", nonBlackRatio(bmp) > 0.02)
    }

    @Test
    fun theChatScreenDrawsEdjosFaceInCyan() {
        val intent = Intent(ctx, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra("test_gate_passed", true)
            putExtra("tab", "chat")
        }
        ActivityScenario.launch<MainActivity>(intent).use { scenario ->
            assertEquals("chat did not reach RESUMED", Lifecycle.State.RESUMED, scenario.state)
            // the frame the device shows, kept as evidence
            capture("02-chat")
            // and the app's own pixels: a system dialog on top of the app cannot make this pass
            var app: Bitmap? = null
            scenario.onActivity { act ->
                val v = act.window.decorView
                if (v.width > 0 && v.height > 0) {
                    val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
                    v.draw(android.graphics.Canvas(b))
                    app = b
                }
            }
            val bmp = app
            assertNotNull("the app drew no view to inspect", bmp)
            assertTrue("the chat screen came up blank", nonBlackRatio(bmp!!) > 0.02)
            val cyan = countCyan(bmp, 0.10, 0.60)
            assertTrue(
                "the face did not draw: only $cyan cyan pixels in the face area. " +
                    describeFaceArea(bmp, 0.10, 0.60),
                cyan >= 300,
            )
        }
    }

    @Test
    fun theVoicesScreenDraws() {
        val bmp = openTab("settings", "03-voices")
        assertTrue("the voices screen came up blank", nonBlackRatio(bmp) > 0.02)
    }

    @Test
    fun theDownloadsScreenDraws() {
        val bmp = openTab("downloads", "04-downloads")
        assertTrue("the downloads screen came up blank", nonBlackRatio(bmp) > 0.02)
    }

    @Test
    fun thePaymentNotificationCarriesEdjosMarkAndCyan() {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val id = "test_ci_mark".hashCode()
        nm.cancel(id)
        ApprovalNotifier.show(
            ctx,
            ReminderItem(
                id = "test_ci_mark",
                kind = "approval",
                title = "تأكيد دفع • إدجو",
                body = "طلب تجريبي",
                amount = "150.00",
                currency = "EGP",
                merchant = "متجر تجريبي",
                reason = "اختبار",
                expiresAtMs = System.currentTimeMillis() + 600_000L
            )
        )
        val end = System.currentTimeMillis() + 8_000
        var posted: android.app.Notification? = null
        while (System.currentTimeMillis() < end) {
            posted = nm.activeNotifications.firstOrNull { it.id == id }?.notification
            if (posted != null) break
            Thread.sleep(200)
        }
        assertNotNull("the payment notification was not posted", posted)
        assertEquals("the notification does not use Edjo's mark", R.drawable.ic_stat_edjo, posted!!.smallIcon.resId)
        assertEquals("the notification accent is not the design system's cyan", 0xFF20FAFD.toInt(), posted.color)
    }
}
