package com.edjo.reminder

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * The local filler: the short sound Edjo makes while the server is still thinking, so a slow turn
 * never sits in silence.
 *
 * The rule is the product decision and lives in [shouldSpeak] so it can be tested without a
 * phone: after [AFTER_MS] of a turn with no server audio and nothing spoken yet, one short line.
 * The server's own filler always wins — if it arrived, this stays quiet.
 *
 * [warmUp] is the other half: the engine is started when the call screen opens, not when the
 * first word is needed, so the first filler does not pay the engine's start-up cost.
 */
object EdjoFiller {

    /** how long a turn may stay silent before a local line is worth it */
    const val AFTER_MS = 600L

    private var tts: TextToSpeech? = null
    private var ready = false
    private var warmStarted = false

    /** Egyptian Arabic, the voice Mido writes in. One short line, never a sentence. */
    private val lines = listOf(
        "ثانية واحدة…",
        "خليني أشوف…",
        "تمام، ببصّ…",
        "أيوة، لحظة…",
        "ماشي، بشوف دلوقتي…"
    )

    /** Deterministic pick, so a test can assert what a turn says. */
    fun pick(seed: Int): String = lines[Math.floorMod(seed, lines.size)]

    /**
     * The whole decision, pure: is a local line due?
     *
     * @param elapsedMs how long the turn has been running
     * @param serverAudioStarted the server's filler or first sentence already played
     * @param localSpoken this turn already used its one local line
     */
    fun shouldSpeak(elapsedMs: Long, serverAudioStarted: Boolean, localSpoken: Boolean): Boolean =
        elapsedMs >= AFTER_MS && !serverAudioStarted && !localSpoken

    fun warmUp(ctx: Context) {
        if (warmStarted) return
        warmStarted = true
        runCatching {
            tts = TextToSpeech(ctx.applicationContext) { status ->
                ready = status == TextToSpeech.SUCCESS
                if (ready) {
                    runCatching { tts?.language = Locale("ar") }
                    runCatching { tts?.setSpeechRate(1.05f) }
                }
            }
        }
    }

    /** True when a line actually started speaking. False when the engine is not ready yet. */
    fun speak(ctx: Context, text: String): Boolean {
        warmUp(ctx)
        val engine = tts ?: return false
        if (!ready) return false
        val ok = runCatching {
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "edjo-filler")
        }.getOrDefault(TextToSpeech.ERROR)
        return ok == TextToSpeech.SUCCESS
    }

    fun stop() {
        runCatching { tts?.stop() }
    }

    fun isReady(): Boolean = ready
}
