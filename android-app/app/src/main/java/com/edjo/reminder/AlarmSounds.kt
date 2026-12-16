package com.edjo.reminder

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri

/** One sound he can pick for the alarm. */
data class AlarmSound(val uri: String, val name: String)

/**
 * The alarm sounds available on this phone, plus a preview so he hears a sound before
 * choosing it. The chosen one is remembered in Prefs and used by RingingService.
 */
object AlarmSounds {
    private var preview: MediaPlayer? = null

    fun list(ctx: Context): List<AlarmSound> {
        val found = runCatching {
            val rm = RingtoneManager(ctx)
            rm.setType(RingtoneManager.TYPE_ALARM)
            (0 until rm.cursor.count).mapNotNull { i ->
                val uri = rm.getRingtoneUri(i) ?: return@mapNotNull null
                AlarmSound(uri.toString(), rm.getRingtone(i)?.getTitle(ctx) ?: ("صوت " + (i + 1)))
            }
        }.getOrDefault(emptyList())
        if (found.isNotEmpty()) return found
        // Some phones ship no alarm tones of their own: fall back to the system default.
        val def = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        return if (def != null) listOf(AlarmSound(def.toString(), "صوت المنبه الافتراضي")) else emptyList()
    }

    fun nameOf(ctx: Context, uri: String): String =
        list(ctx).firstOrNull { it.uri == uri }?.name ?: "صوت المنبه الافتراضي"

    fun preview(ctx: Context, uri: String) {
        stopPreview()
        runCatching {
            preview = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(ctx, Uri.parse(uri))
                isLooping = false
                prepare()
                start()
                setOnCompletionListener { stopPreview() }
            }
        }
    }

    fun stopPreview() {
        runCatching { preview?.stop() }
        runCatching { preview?.release() }
        preview = null
    }
}
