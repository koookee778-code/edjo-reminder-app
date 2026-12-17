package com.edjo.reminder

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs on a real Android device/emulator (CI: Android 14 x86_64).
 * Proves the payment notification is actually posted by the system with the
 * sound channel and the two action buttons, and that the PIN gate gates the ack.
 */
@RunWith(AndroidJUnit4::class)
class ApprovalFlowTest {
    private val ctx: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private val nm: NotificationManager
        get() = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    @Before
    fun prepare() {
        // A locked device shows the activity but never gives it window focus, and Espresso then
        // waits ten seconds and fails on a root that cannot take focus.
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("wm dismiss-keyguard").close()
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("input keyevent 82").close()
        Thread.sleep(500)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            InstrumentationRegistry.getInstrumentation().uiAutomation
                .executeShellCommand("pm grant " + ctx.packageName + " android.permission.POST_NOTIFICATIONS")
                .close()
        }
        Prefs.setPin(ctx, null)
        Prefs.setPaymentSoundEnabled(ctx, true)
        Prefs.setLastAck(ctx, "")
        listOf("test_ci_notif", "test_ci_silent", "test_ci_expired").forEach { nm.cancel(it.hashCode()) }
    }

    /** Notification delivery is asynchronous on a real device, so wait for it. */
    private fun awaitPosted(id: Int, timeoutMs: Long = 8_000): android.app.Notification? {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            val hit = nm.activeNotifications.firstOrNull { it.id == id }?.notification
            if (hit != null) return hit
            Thread.sleep(200)
        }
        return null
    }

    private fun sample(id: String, expiresInMs: Long = 600_000L) = ReminderItem(
        id = id,
        kind = "approval",
        title = "تأكيد دفع • Edjo",
        body = "طلب تجريبي",
        amount = "150.00",
        currency = "EGP",
        merchant = "متجر تجريبي",
        reason = "اختبار",
        expiresAtMs = System.currentTimeMillis() + expiresInMs
    )

    @Test
    fun paymentNotificationHasTwoActionsAndASound() {
        ApprovalNotifier.show(ctx, sample("test_ci_notif"))
        val posted = awaitPosted("test_ci_notif".hashCode())
        assertNotNull("payment notification was not posted", posted)
        assertEquals(ApprovalNotifier.CH_PAYMENT, posted!!.channelId)
        // Two choices, then the direction box: all three answer without opening the app.
        assertEquals(3, posted.actions.size)
        assertEquals("تأكيد الدفع ✅", posted.actions[0].title.toString())
        assertEquals("تأكيد عدم الدفع ❌", posted.actions[1].title.toString())
        assertEquals("توجيه ✍️", posted.actions[2].title.toString())
        assertTrue(
            "the direction action carries no text box",
            (posted.actions[2].remoteInputs?.size ?: 0) > 0,
        )

        val channel = nm.getNotificationChannel(ApprovalNotifier.CH_PAYMENT)
        assertNotNull("payment channel missing", channel)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel!!.importance)
        assertNotNull("payment channel has no sound", channel.sound)
        assertTrue("payment channel does not vibrate", channel.shouldVibrate())
    }

    @Test
    fun silentSettingUsesTheSilentChannel() {
        Prefs.setPaymentSoundEnabled(ctx, false)
        ApprovalNotifier.show(ctx, sample("test_ci_silent"))
        val posted = awaitPosted("test_ci_silent".hashCode())
        assertNotNull("silent notification not posted", posted)
        assertEquals(ApprovalNotifier.CH_PAYMENT_SILENT, posted!!.channelId)
        val silent = nm.getNotificationChannel(ApprovalNotifier.CH_PAYMENT_SILENT)
        assertNotNull("silent channel missing", silent)
        assertNull("silent channel must have no sound", silent!!.sound)
    }

    @Test
    fun expiredPaymentHasNoButtons() {
        ApprovalNotifier.show(ctx, sample("test_ci_expired", expiresInMs = -60_000L))
        val posted = awaitPosted("test_ci_expired".hashCode())
        assertNotNull("expired notification not posted", posted)
        assertEquals(0, posted!!.actions?.size ?: 0)
    }

    @Test
    fun wrongPinIsRejectedAndRightPinRecordsTheApproval() {
        Prefs.setPin(ctx, "4321")
        ActivityScenario.launch<PinGateActivity>(gateIntent("test_ci_pin_wrong")).use { scenario ->
            scenario.onActivity { activity ->
                val input = activity.findViewById<android.widget.EditText>(R.id.pin_input)
                val confirm = activity.findViewById<android.widget.Button>(R.id.pin_confirm)
                val error = activity.findViewById<android.widget.TextView>(R.id.pin_error)
                // Espresso needs the window to hold focus, which a locked or half-awake emulator
                // never grants; the screen's own views can be driven directly instead.
                input.setText("1111")
                confirm.performClick()
                val deadline = System.currentTimeMillis() + 5_000
                while (System.currentTimeMillis() < deadline && error.visibility != android.view.View.VISIBLE) {
                    Thread.sleep(20)
                }
                assertEquals("a wrong PIN must say so", android.view.View.VISIBLE, error.visibility)
                assertTrue("wrong PIN must not be acknowledged", Prefs.lastAck(ctx).isEmpty())

                input.setText("4321")
                confirm.performClick()
            }
            val deadline = System.currentTimeMillis() + 5_000
            while (System.currentTimeMillis() < deadline && !Prefs.lastAck(ctx).contains("approve")) {
                Thread.sleep(20)
            }
        }
        val ack = Prefs.lastAck(ctx)
        assertTrue("approve was not recorded: " + ack, ack.contains("approve"))
        Prefs.setPin(ctx, null)
    }

    @Test
    fun approveWithoutPinRecordsTheApprovalAndSuggestsAPin() {
        Prefs.setPin(ctx, null)
        Prefs.setPinSuggestionPending(ctx, false)
        EventAck.send(ctx, "test_ci_nopin", "action", "approve", "تأكيد الدفع", null)
        val ack = Prefs.lastAck(ctx)
        assertTrue("approve without PIN was not recorded: " + ack, ack.contains("approve"))
        assertTrue("PIN suggestion was not queued after a no-PIN approval", Prefs.pinSuggestionPending(ctx))
    }

    private fun gateIntent(eventId: String, actionId: String = "approve", label: String = "تأكيد الدفع") =
        Intent(ctx, PinGateActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra("event_id", eventId)
            putExtra("action_id", actionId)
            putExtra("action_label", label)
            putExtra("amount_text", "150.00 EGP")
            putExtra("merchant", "متجر تجريبي")
        }
}
