package com.edjo.reminder

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

object GentleAudio {
    private var ringtone: Ringtone? = null
    private var player: MediaPlayer? = null
    @Volatile var isSpeaking: Boolean = false
        private set

    /** Soft two-note warm chime (gentle, non-jarring) via AudioTrack. */
    fun playGentleChime() {
        Thread {
            try {
                val sampleRate = 22050
                val notes = listOf(659.25 to 0.22, 880.0 to 0.35) // E5 -> A5 warm bell
                val totalSamples = notes.sumOf { (it.second * sampleRate).toInt() }
                val pcm = ShortArray(totalSamples)
                var offset = 0
                for ((freq, dur) in notes) {
                    val count = (dur * sampleRate).toInt()
                    for (i in 0 until count) {
                        val t = i.toDouble() / sampleRate
                        val env = exp(-t * 6.5) * (1.0 - exp(-t * 120.0))
                        val sample = (sin(2.0 * PI * freq * t) * env * 12000.0).toInt().toShort()
                        pcm[offset + i] = sample
                    }
                    offset += count
                }
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(pcm, 0, pcm.size)
                track.play()
                Thread.sleep(750)
                track.stop()
                track.release()
            } catch (_: Exception) {
            }
        }.start()
    }

    fun startRinging(ctx: Context) {
        stopRinging()
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ringtone = RingtoneManager.getRingtone(ctx, uri)?.apply {
                audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .build()
                play()
            }
        } catch (_: Exception) {
        }
    }

    fun stopRinging() {
        runCatching { ringtone?.stop() }
        ringtone = null
    }

    /** Plays the bytes and suspends until the track finishes, so queued replies play back to back. */
    suspend fun playMp3BytesAwait(ctx: Context, bytes: ByteArray, speakerphone: Boolean = true) {
        val finished = CompletableDeferred<Unit>()
        playMp3Bytes(ctx, bytes, speakerphone) { if (!finished.isCompleted) finished.complete(Unit) }
        finished.await()
    }

    suspend fun playMp3Bytes(ctx: Context, bytes: ByteArray, speakerphone: Boolean = true, onDone: () -> Unit = {}) {
        withContext(Dispatchers.Main) {
            stopMp3()
            if (bytes.isEmpty()) {
                onDone()
                return@withContext
            }
            val isWav = bytes.size >= 12 &&
                bytes[0] == 'R'.code.toByte() &&
                bytes[1] == 'I'.code.toByte() &&
                bytes[2] == 'F'.code.toByte() &&
                bytes[3] == 'F'.code.toByte()
            val ext = if (isWav) ".wav" else ".mp3"
            val tmp = File.createTempFile("edjo_tts_", ext, ctx.cacheDir)
            tmp.writeBytes(bytes)
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            am?.mode = AudioManager.MODE_IN_COMMUNICATION
            am?.isSpeakerphoneOn = speakerphone
            try {
                isSpeaking = true
                player = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    setDataSource(tmp.absolutePath)
                    setOnCompletionListener {
                        android.util.Log.i("EdjoVoice", "playback-done")
                        EdjoAudioLevel.stopFollowing()
                        isSpeaking = false
                        tmp.delete()
                        onDone()
                    }
                    setOnErrorListener { _, _, _ ->
                        EdjoAudioLevel.stopFollowing()
                        isSpeaking = false
                        tmp.delete()
                        onDone()
                        true
                    }
                    prepare()
                    start()
                    android.util.Log.i("EdjoVoice", "playback-start bytes=${bytes.size}")
                    // the eyes follow this clip's own loudness, frame by frame
                    EdjoAudioLevel.follow(this)
                }
            } catch (_: Exception) {
                isSpeaking = false
                tmp.delete()
                onDone()
            }
        }
    }

    fun stopMp3() {
        isSpeaking = false
        EdjoAudioLevel.stopFollowing()
        runCatching {
            player?.stop()
            player?.release()
        }
        player = null
    }

    /** Gentle soft descending 3-tone indicator when server is offline / unreachable. */
    fun playOfflineTone() {
        Thread {
            try {
                val sampleRate = 22050
                val notes = listOf(480.0 to 0.16, 380.0 to 0.22)
                val totalSamples = notes.sumOf { (it.second * sampleRate).toInt() }
                val pcm = ShortArray(totalSamples)
                var offset = 0
                for ((freq, dur) in notes) {
                    val count = (dur * sampleRate).toInt()
                    for (i in 0 until count) {
                        val t = i.toDouble() / sampleRate
                        val env = exp(-t * 8.0) * (1.0 - exp(-t * 100.0))
                        pcm[offset + i] = (sin(2.0 * PI * freq * t) * env * 10000.0).toInt().toShort()
                    }
                    offset += count
                }
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(pcm, 0, pcm.size)
                track.play()
                Thread.sleep(450)
                track.stop()
                track.release()
            } catch (_: Exception) {
            }
        }.start()
    }
}
