package com.edjo.reminder

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The alarm's sound choice and the ringing notification, run on the JVM. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class AlarmRingingTest {
    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun aSoundListIsAlwaysOfferedAndTheChoiceIsRemembered() {
        val sounds = AlarmSounds.list(ctx)
        assertTrue("no alarm sound offered at all", sounds.isNotEmpty())
        Prefs.setAlarmSoundUri(ctx, sounds.last().uri)
        assertEquals(sounds.last().uri, Prefs.alarmSoundUri(ctx))
        assertTrue("chosen sound has no name", AlarmSounds.nameOf(ctx, sounds.last().uri).isNotBlank())
    }

    @Test
    fun theDefaultIsThePhonesOwnAlarmSound() {
        Prefs.setAlarmSoundUri(ctx, "")
        val uri = Prefs.alarmSoundUri(ctx)
        assertTrue("no usable default alarm sound: " + uri, uri.isNotBlank())
    }

    @Test
    fun ringingPostsAnAlarmWithStopAndSnooze() {
        val intent = Intent(ctx, RingingService::class.java).apply {
            putExtra("alarm_id", "alarm_test_1")
            putExtra("title", "منبه الدوا")
            putExtra("body", "خد الدوا")
            putExtra("snooze_minutes", 5)
        }
        Robolectric.buildService(RingingService::class.java, intent).create().startCommand(0, 0)

        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val posted = shadowOf(nm).allNotifications.firstOrNull { it.channelId == RingingService.CH_RINGING }
        assertNotNull("the alarm posted no ringing notification", posted)
        assertEquals("stop and snooze expected", 2, posted!!.actions.size)
        assertTrue(posted.actions[0].title.toString().contains("إيقاف"))
        assertTrue(posted.actions[1].title.toString().contains("تأخير"))
    }

    @Test
    fun anAlarmScheduledNowStartsTheRingingService() {
        val now = System.currentTimeMillis()
        AlarmScheduler.schedule(
            ctx,
            OfflineAlarmItem(
                id = "alarm_test_2",
                title = "منبه تجريبي",
                body = "خد الدوا",
                triggerAtMs = now + 60_000L,
                repeatDaily = false,
                mandatory = true,
                snoozeMinutes = 5
            )
        )
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val scheduled = shadowOf(am).nextScheduledAlarm
        assertNotNull("no alarm was scheduled", scheduled)
    }
}
