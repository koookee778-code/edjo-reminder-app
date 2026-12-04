package com.edjo.reminder

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.widget.Button
import android.widget.EditText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.Shadows.shadowOf

/**
 * Runs the real Android framework classes on the JVM (Robolectric). This proves the
 * notification, the channel settings and the PIN screen behave - it is not a device run,
 * so it says nothing about audible sound on a phone.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class ApprovalRobolectricTest {
    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        Prefs.setPin(ctx, null)
        Prefs.setPaymentSoundEnabled(ctx, true)
        Prefs.setPinSuggestionPending(ctx, false)
        Prefs.setLastAck(ctx, "")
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
    fun paymentNotificationIsPostedWithTwoActionsAndASoundChannel() {
        ApprovalNotifier.show(ctx, sample("test_robo_1"))
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val posted = shadowOf(nm).allNotifications.firstOrNull {
            it.channelId == ApprovalNotifier.CH_PAYMENT
        }
        assertNotNull("no notification posted on the payment channel", posted)
        assertEquals(2, posted!!.actions.size)
        assertEquals("تأكيد الدفع ✅", posted.actions[0].title.toString())

        val channel = nm.getNotificationChannel(ApprovalNotifier.CH_PAYMENT)
        assertNotNull("payment channel missing", channel)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel!!.importance)
        assertNotNull("payment channel has no sound", channel.sound)
        assertTrue("payment channel does not vibrate", channel.shouldVibrate())
    }

    @Test
    fun silentSettingSwitchesToTheSilentChannel() {
        Prefs.setPaymentSoundEnabled(ctx, false)
        ApprovalNotifier.show(ctx, sample("test_robo_silent"))
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val posted = shadowOf(nm).allNotifications.firstOrNull { it.channelId == ApprovalNotifier.CH_PAYMENT_SILENT }
        assertNotNull("silent channel notification missing", posted)
    }

    @Test
    fun pinScreenRejectsAWrongPinAndAcceptsTheRightOne() {
        Prefs.setPin(ctx, "4321")
        val intent = Intent(ctx, PinGateActivity::class.java).apply {
            putExtra("event_id", "test_robo_pin")
            putExtra("action_id", "approve")
            putExtra("action_label", "تأكيد الدفع")
            putExtra("amount_text", "150.00 EGP")
            putExtra("merchant", "متجر تجريبي")
        }
        val controller = Robolectric.buildActivity(PinGateActivity::class.java, intent).setup()
        val activity = controller.get()
        val input = activity.findViewById<EditText>(R.id.pin_input)
        val confirm = activity.findViewById<Button>(R.id.pin_confirm)

        input.setText("1111")
        confirm.performClick()
        assertTrue("wrong PIN must not be acknowledged", Prefs.lastAck(ctx).isEmpty())
        assertEquals("", input.text.toString())

        input.setText("4321")
        confirm.performClick()
        val ack = Prefs.lastAck(ctx)
        assertTrue("approve was not recorded: " + ack, ack.contains("approve"))
        assertTrue("PIN screen stayed open after a correct PIN", activity.isFinishing)
    }

    @Test
    fun confirmingWithoutAPinAsksHimToSetOneNextTime() {
        EventAck.send(ctx, "evt_real_1", "action", "approve", "تأكيد الدفع", null)
        assertTrue("PIN suggestion was not flagged", Prefs.pinSuggestionPending(ctx))
    }

    @Test
    fun confirmingWithAPinDoesNotNagAgain() {
        Prefs.setPin(ctx, "4321")
        EventAck.send(ctx, "evt_real_2", "action", "approve", "تأكيد الدفع", null)
        assertTrue(!Prefs.pinSuggestionPending(ctx))
    }
}
