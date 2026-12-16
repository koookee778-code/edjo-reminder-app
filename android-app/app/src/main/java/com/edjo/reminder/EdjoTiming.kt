package com.edjo.reminder

import android.util.Log

/**
 * Where a voice turn actually spent its time. One record per turn, kept in memory for the last
 * twenty turns so the numbers can be read off a device instead of guessed:
 *
 *   micStopAt        the app stopped recording
 *   firstAudioAt     the first audio frame started playing (server audio or a local filler)
 *   firstSentenceAt  the first server sentence's audio arrived
 *   doneAt           the turn was closed
 */
data class TurnTiming(
    val turnId: String,
    val micStopAt: Long,
    var firstAudioAt: Long? = null,
    var firstSentenceAt: Long? = null,
    var doneAt: Long? = null,
    var fillerUsed: Boolean = false
) {
    /** milliseconds from mic stop to the first sound, or null if nothing played yet */
    fun firstAudioMs(): Long? = firstAudioAt?.let { it - micStopAt }
    fun firstSentenceMs(): Long? = firstSentenceAt?.let { it - micStopAt }
    fun totalMs(): Long? = doneAt?.let { it - micStopAt }

    fun summary(): String {
        val first = firstAudioMs()?.let { "${it}ms" } ?: "—"
        val sentence = firstSentenceMs()?.let { "${it}ms" } ?: "—"
        val total = totalMs()?.let { "${it}ms" } ?: "—"
        val filler = if (fillerUsed) " filler" else ""
        return "turn $turnId: firstAudio $first, firstSentence $sentence, total $total$filler"
    }
}

/** Keeps the last [CAP] turns. Thread-safe because the audio thread and the UI both write here. */
object EdjoTiming {
    private const val TAG = "EdjoTiming"
    private const val CAP = 20
    private val turns = ArrayDeque<TurnTiming>()

    @Synchronized
    fun start(turnId: String, micStopAt: Long = System.currentTimeMillis()): TurnTiming {
        val t = TurnTiming(turnId = turnId, micStopAt = micStopAt)
        turns.addLast(t)
        while (turns.size > CAP) turns.removeFirst()
        return t
    }

    @Synchronized
    fun firstAudio(turnId: String, at: Long = System.currentTimeMillis(), filler: Boolean = false) {
        val t = turns.lastOrNull { it.turnId == turnId } ?: return
        if (t.firstAudioAt == null) t.firstAudioAt = at
        if (filler) t.fillerUsed = true
    }

    @Synchronized
    fun firstSentence(turnId: String, at: Long = System.currentTimeMillis()) {
        val t = turns.lastOrNull { it.turnId == turnId } ?: return
        if (t.firstSentenceAt == null) t.firstSentenceAt = at
    }

    @Synchronized
    fun done(turnId: String, at: Long = System.currentTimeMillis()) {
        val t = turns.lastOrNull { it.turnId == turnId } ?: return
        t.doneAt = at
        Log.i(TAG, t.summary())
    }

    @Synchronized
    fun recent(): List<TurnTiming> = turns.toList()
}
