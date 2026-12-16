package com.edjo.reminder

import android.media.MediaPlayer
import android.media.audiofx.Visualizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * How loud Edjo is right now, 0..1, for the eyes to follow.
 *
 * Two real sources, no timer behind it: while a reply clip plays, a [Visualizer] taps that
 * player's own audio session (that is Edjo's voice), and while the user talks the call loop feeds
 * in the microphone RMS it already computes. A device whose Visualizer refuses to attach reports
 * 0, which leaves the eyes calm — it never fakes a rhythm it cannot hear.
 */
object EdjoAudioLevel {

    private val _level = MutableStateFlow(0f)
    val level: StateFlow<Float> = _level

    private var visualizer: Visualizer? = null

    fun set(v: Float) {
        _level.value = v.coerceIn(0f, 1f)
    }

    /** Follows a playing clip until [stopFollowing] or the clip ends. Safe to call twice. */
    fun follow(player: MediaPlayer) {
        stopFollowing()
        runCatching {
            val session = player.audioSessionId
            if (session == 0) return
            val v = Visualizer(session)
            // 128 samples at ~1/4 of the max rate: a real waveform, cheap on a 1 GB phone
            v.captureSize = Visualizer.getCaptureSizeRange()[0]
            v.setDataCaptureListener(
                object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(vz: Visualizer?, waveform: ByteArray?, rate: Int) {
                        if (waveform == null || waveform.isEmpty()) return
                        var sum = 0.0
                        for (b in waveform) {
                            val s = (b.toInt() and 0xFF) - 128
                            sum += s.toDouble() * s
                        }
                        val rms = kotlin.math.sqrt(sum / waveform.size) / 128.0
                        // ordinary speech sits near 0.3 rms; scale it so the eyes use the range
                        set((rms * 3.2).toFloat())
                    }

                    override fun onFftDataCapture(vz: Visualizer?, fft: ByteArray?, rate: Int) = Unit
                },
                Visualizer.getMaxCaptureRate() / 4,
                true,
                false
            )
            v.enabled = true
            visualizer = v
        }.onFailure { visualizer = null }
    }

    fun stopFollowing() {
        runCatching {
            visualizer?.enabled = false
            visualizer?.release()
        }
        visualizer = null
        set(0f)
    }
}
