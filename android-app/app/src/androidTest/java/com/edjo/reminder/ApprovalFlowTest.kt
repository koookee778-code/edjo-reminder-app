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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.typeText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId

@RunWith(AndroidJUnit4::class)
class ApprovalFlowTest {
    private val ctx: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun grantNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            InstrumentationRegistry.getInstrumentation().uiAutomation
                .executeShellCommand("pm grant " + ctx.packageName + " android.permission.POST_NOTIFICATIONS")
                .close()
        }
        Prefs.setPin(ctx, null)
        Prefs.setPaymentSoundEnabled(ctx, true)
    }

    private fun sample(id: String) = ReminderItem(
        id = id,
        kind = "approval",
        title = "تأكيد دفع • Edjo",
        body = "طلب تجريبي",
        amount = "150.00",
        currency = "EGP",
        merchant = "متجر تجريبي",
        reason = "اختبار",
        expiresAtMs = System.currentTimeMillis() + 600_000L
    )

    @Test
    fun paymentNotificationHasTwoActionsAndASound() {
        ApprovalNotifier.show(ctx, sample("test_ci_notif"))
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val posted = nm.activeNotifications.firstOrNull {
            it.notification.channelId == ApprovalNotifier.CH_PAYMENT
        }
        assertNotNull("no notification on " + ApprovalNotifier.CH_PAYMENT, posted)
        assertEquals(2, posted!!.notification.actions.size)
        assertEquals("تأكيد الدفع ✅", posted.notification.actions[0].title.toString())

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
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val posted = nm.activeNotifications.firstOrNull { it.id == "test_ci_silent".hashCode() }
        assertNotNull(posted)
        assertEquals(ApprovalNotifier.CH_PAYMENT_SILENT, posted!!.notification.channelId)
        Prefs.setPaymentSoundEnabled(ctx, true)
    }

    @Test
    fun pinGateRejectsAWrongPinAndAcceptsTheRightOne() {
        Prefs.setPin(ctx, "4321")
        Prefs.setLastAck(ctx, "")
        val intent = Intent(ctx, PinGateActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra("event_id", "test_ci_pin")
            putExtra("action_id", "approve")
            putExtra("action_label", "تأكيد الدفع")
            putExtra("amount_text", "150.00 EGP")
            putExtra("merchant", "متجر تجريبي")
        }
        ActivityScenario.launch<PinGateActivity>(intent).use {
            onView(withId(R.id.pin_input)).perform(click(), typeText("1111"))
            onView(withId(R.id.pin_confirm)).perform(click())
            onView(withId(R.id.pin_error)).check(matches(isDisplayed()))
            assertTrue("wrong PIN must not be acknowledged", Prefs.lastAck(ctx).isEmpty())

            onView(withId(R.id.pin_input)).perform(click(), typeText("4321"))
            onView(withId(R.id.pin_confirm)).perform(click())
        }
        val ack = Prefs.lastAck(ctx)
        assertTrue("approve was not recorded: " + ack, ack.contains("approve"))
        Prefs.setPin(ctx, null)
    }
}
