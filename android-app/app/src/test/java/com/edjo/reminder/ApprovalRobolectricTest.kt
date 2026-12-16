package com.edjo.reminder

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.app.RemoteInput
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
        // Robolectric has no sensor; production asks the phone, tests say what it should be.
        Biometrics.overrideForTests = false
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
        assertEquals("two choices plus the direction box", 3, posted!!.actions.size)
        assertEquals("تأكيد الدفع ✅", posted.actions[0].title.toString())
        assertEquals("تأكيد عدم الدفع ❌", posted.actions[1].title.toString())

        val channel = nm.getNotificationChannel(ApprovalNotifier.CH_PAYMENT)
        assertNotNull("payment channel missing", channel)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel!!.importance)
        assertNotNull("payment channel has no sound", channel.sound)
        assertTrue("payment channel does not vibrate", channel.shouldVibrate())
    }

    @Test
    fun theDirectionBoxIsOnTheNotificationAndAnswersWithoutOpeningTheApp() {
        ApprovalNotifier.show(ctx, sample("test_robo_note"))
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val posted = shadowOf(nm).allNotifications.first { it.channelId == ApprovalNotifier.CH_PAYMENT }
        val reply = posted.actions.last()
        assertTrue("last action is not the direction box: " + reply.title, reply.title.toString().contains("توجيه"))
        val inputs = reply.remoteInputs
        assertNotNull("the direction action carries no text input", inputs)
        assertEquals(ApprovalNotifier.REPLY_KEY, inputs!!.first().resultKey)
    }

    @Test
    fun aTypedDirectionIsRecordedAsANoteAgainstTheEvent() {
        val remote = RemoteInput.Builder(ApprovalNotifier.REPLY_KEY).setLabel("اكتب").build()
        val intent = Intent(ctx, ActionReceiver::class.java).apply {
            action = "com.edjo.reminder.TEST_NOTE"
            putExtra("event_id", "test_robo_note_ack")
            putExtra("action_type", "note")
        }
        val results = Bundle().apply { putCharSequence(ApprovalNotifier.REPLY_KEY, "خليها بكرة الصبح") }
        RemoteInput.addResultsToIntent(arrayOf(remote), intent, results)

        ActionReceiver().onReceive(ctx, intent)

        val ack = Prefs.lastAck(ctx)
        assertTrue("note was not acknowledged: " + ack, ack.contains("note"))
        assertEquals("خليها بكرة الصبح", Prefs.lastNote(ctx, "test_robo_note_ack"))
    }

    @Test
    fun theChoicesTheEventCarriesAreTheOnesShown() {
        val item = sample("test_robo_choices").copy(
            actions = listOf(
                ActionChoice("approve", "ادفع"),
                ActionChoice("decline", "متدفعش"),
                ActionChoice("later", "بعدين")
            )
        )
        ApprovalNotifier.show(ctx, item)
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val posted = shadowOf(nm).allNotifications.first { it.channelId == ApprovalNotifier.CH_PAYMENT }
        assertEquals("ادفع", posted.actions[0].title.toString())
        assertEquals("متدفعش", posted.actions[1].title.toString())
    }

    @Test
    fun withoutAFingerprintOrAPinTheTypedCodeScreenIsTheGate() {
        // Robolectric has no enrolled fingerprint, which is the same situation as a phone
        // without one: the app must fall back to the typed code, never to "just approve".
        Prefs.setPin(ctx, "4321")
        val intent = Intent(ctx, PinGateActivity::class.java).apply {
            putExtra("event_id", "test_robo_fallback")
            putExtra("action_id", "approve")
        }
        val activity = Robolectric.buildActivity(PinGateActivity::class.java, intent).setup().get()
        assertNotNull("the typed code screen did not appear", activity.findViewById<EditText>(R.id.pin_input))
        assertTrue("gate closed itself without an answer", !activity.isFinishing)
    }

    @Test
    fun whenThePhoneHasAFingerprintTheGateAsksForItFirst() {
        Biometrics.overrideForTests = true
        Prefs.setPin(ctx, "4321")
        val intent = Intent(ctx, PinGateActivity::class.java).apply {
            putExtra("event_id", "test_robo_bio")
            putExtra("action_id", "approve")
            putExtra("amount_text", "150.00 EGP")
        }
        val activity = Robolectric.buildActivity(PinGateActivity::class.java, intent).setup().get()
        assertNotNull("fingerprint screen missing", activity.findViewById<TextView>(R.id.pin_bio_status))
        assertNotNull("no way back to the typed code", activity.findViewById<Button>(R.id.pin_use_code))
        assertNull("the typed code screen must not be shown first", activity.findViewById<EditText>(R.id.pin_input))
        assertTrue("the gate approved without any check", Prefs.lastAck(ctx).isEmpty())
        assertTrue("gate closed itself without an answer", !activity.isFinishing)
    }

    @Test
    fun theProviderLinkOpensAKeyScreenAndRefusesWhenNotPaired() {
        val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("edjo://provider?id=groq&name=Groq&event=evt_prov_1"))
        val activity = Robolectric.buildActivity(ProviderKeyActivity::class.java, intent).setup().get()
        val input = activity.findViewById<EditText>(R.id.provider_key_input)
        assertNotNull("the provider key screen did not open from the link", input)

        input.setText("sk-test-123")
        activity.findViewById<Button>(R.id.provider_save).performClick()
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        // the save runs off the main thread; wait for the screen to answer instead of sleeping
        val statusView = activity.findViewById<TextView>(R.id.provider_status)
        val sending = statusView.text.toString()
        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            // it starts on "بيبعت…"; the answer is whatever replaces it
            if (statusView.text.toString() != sending) break
            Thread.sleep(20)
        }

        // Not paired in this test: it must say so, and the key must not be kept anywhere on the phone.
        val status = statusView.text.toString()
        assertTrue("no honest message shown: " + status, status.contains("مش مربوط"))
        assertEquals("", Prefs.lastNote(ctx, "evt_prov_1"))
        assertTrue("the key leaked into the ack record", !Prefs.lastAck(ctx).contains("sk-test"))
    }

    @Test
    fun aDownloadRequestGoesToThePhonesDownloadManager() {
        val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as android.app.DownloadManager
        val item = ReminderItem(
            id = "test_dl_1",
            kind = "download",
            title = "أغنية",
            body = "نزّل لي الملف ده",
            url = "https://example.com/song.mp3",
            fileName = "song.mp3"
        )
        val before = shadowOf(dm).requestCount
        FileDownloader.start(ctx, item)
        assertEquals(
            "the download was not handed to the phone's download manager: " + FileDownloader.lastError,
            before + 1,
            shadowOf(dm).requestCount
        )
    }

    @Test
    fun aDownloadWithNoUsableLinkIsRefusedInsteadOfQueued() {
        val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as android.app.DownloadManager
        val before = shadowOf(dm).requestCount
        val id = FileDownloader.start(ctx, ReminderItem(id = "test_dl_2", kind = "download", title = "x", body = "", url = "not-a-link"))
        assertEquals("nothing should be queued for a bad link", 0L, id)
        assertEquals(before, shadowOf(dm).requestCount)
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
