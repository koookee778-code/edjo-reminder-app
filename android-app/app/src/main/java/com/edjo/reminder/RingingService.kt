package com.edjo.reminder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

/**
 * The alarm ringing itself: the sound he picked, at the phone's alarm volume, until he
 * stops it or snoozes it from the notification. The interactive call screen is opened
 * separately by the alarm notification, so the sound never depends on the screen.
 */
class RingingService : Service() {
    companion object {
        const val CH_RINGING = "edjo_ringing"
        const val ACTION_STOP = "com.edjo.reminder.RING_STOP"
        const val ACTION_SNOOZE = "com.edjo.reminder.RING_SNOOZE"
        private const val NOTIF_ID = 7801
    }

    private var player: MediaPlayer? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopRinging()
                return START_NOT_STICKY
            }
            ACTION_SNOOZE -> {
                val id = intent.getStringExtra("alarm_id").orEmpty()
                val title = intent.getStringExtra("title").orEmpty().ifBlank { "إدجو" }
                val body = intent.getStringExtra("body").orEmpty()
                val mins = intent.getIntExtra("snooze_minutes", 5)
                if (id.isNotBlank()) AlarmScheduler.snoozeNow(this, id, title, body, mins, true)
                stopRinging()
                return START_NOT_STICKY
            }
        }

        val title = intent?.getStringExtra("title").orEmpty().ifBlank { "منبه إدجو" }
        val body = intent?.getStringExtra("body").orEmpty()
        val alarmId = intent?.getStringExtra("alarm_id").orEmpty()
        val mins = intent?.getIntExtra("snooze_minutes", 5) ?: 5

        startForeground(NOTIF_ID, buildNotification(title, body, alarmId, mins))
        startRinging()
        return START_STICKY
    }

    private fun channel(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        // Silent on purpose: the sound comes from the player below, so it never doubles up.
        nm.createNotificationChannel(
            NotificationChannel(CH_RINGING, "رنين منبه إدجو", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 500, 300, 500, 300, 500)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )
    }

    private fun buildNotification(title: String, body: String, alarmId: String, mins: Int): Notification {
        channel(this)
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, RingingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val snooze = PendingIntent.getService(
            this, 2,
            Intent(this, RingingService::class.java).setAction(ACTION_SNOOZE).apply {
                putExtra("alarm_id", alarmId)
                putExtra("title", title)
                putExtra("body", body)
                putExtra("snooze_minutes", mins)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val open = PendingIntent.getActivity(
            this, 3,
            Intent(this, CallActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra("event_id", alarmId)
                putExtra("incoming", true)
                putExtra("reason", "$title — $body")
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CH_RINGING)
            .setSmallIcon(R.drawable.ic_stat_edjo)
            .setColor(0xFF20FAFD.toInt())
            .setColorized(false)
            .setLargeIcon(android.graphics.BitmapFactory.decodeResource(resources, R.drawable.edjo_face))
            .setContentTitle(title)
            .setContentText(body.ifBlank { "حان الموعد" })
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setFullScreenIntent(open, true)
            .setContentIntent(open)
            .addAction(0, "إيقاف", stop)
            .addAction(0, "تأخير $mins دقايق", snooze)
            .build()
    }

    private fun startRinging() {
        if (player != null) return
        val uri = Prefs.alarmSoundUri(this)
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        runCatching {
            am.setStreamVolume(
                AudioManager.STREAM_ALARM,
                am.getStreamMaxVolume(AudioManager.STREAM_ALARM),
                0
            )
        }
        player = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(this@RingingService, android.net.Uri.parse(uri))
                isLooping = true
                prepare()
                start()
            }
        }.getOrNull()
    }

    private fun stopRinging() {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        runCatching { stopForeground(true) }
        stopSelf()
    }

    override fun onDestroy() {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        super.onDestroy()
    }
}
