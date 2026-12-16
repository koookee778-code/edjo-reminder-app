package com.edjo.reminder

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The task mirror and the turn timing are plain bookkeeping: they must never lie or block. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class TasksAndTimingTest {

    private fun ctx() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @org.junit.Before
    fun fresh() {
        EdjoTasks.resetForTests()
    }

    @Test
    fun aRunningDownloadShowsUpAsATaskAndFinishesItself() {
        val c = ctx()
        DownloadStore.save(
            c,
            listOf(
                DownloadRecord(
                    id = "dl1", url = "https://example.invalid/a.mp3", fileName = "a.mp3",
                    status = "downloading", bytes = 40, totalBytes = 100, startedAtMs = 5L
                )
            )
        )
        EdjoTasks.syncFromDownloads(c)
        val line = EdjoTasks.headline()
        assertTrue("the running download must show up: $line", line!!.contains("a.mp3"))
        assertTrue("progress must be in the line: $line", line.contains("40%"))
        assertTrue(EdjoTasks.active().any { it.id == "download:dl1" && it.cancellable })

        // it reaches the store as done: the line must clear on its own, without the app guessing
        DownloadStore.save(
            c,
            listOf(
                DownloadRecord(
                    id = "dl1", url = "https://example.invalid/a.mp3", fileName = "a.mp3",
                    status = "done", bytes = 100, totalBytes = 100, startedAtMs = 5L
                )
            )
        )
        EdjoTasks.syncFromDownloads(c)
        assertNull("a finished download must leave the line: ${EdjoTasks.headline()}", EdjoTasks.headline())
    }

    @Test
    fun aCancelledTaskIsDroppedFromTheLine() {
        val c = ctx()
        EdjoTasks.upsert(c, EdjoTask(id = "download:dl2", title = "b.mp3", state = "running", cancellable = true, label = "بنزّل b.mp3"))
        assertTrue(EdjoTasks.headline()!!.contains("b.mp3"))
        EdjoTasks.cancel(c, "download:dl2")
        assertNull("a cancelled task must not stay on the line", EdjoTasks.headline())
    }

    @Test
    fun activeTasksHeadlineCountsProgressAndTheRest() {
        val c = ctx()
        EdjoTasks.upsert(c, EdjoTask(id = "a", title = "تنزيل الملف", state = "running", step = 1, total = 3, label = "بنزّل الملف"))
        EdjoTasks.upsert(c, EdjoTask(id = "b", title = "فكرني بكرة", state = "queued"))
        val line = EdjoTasks.headline()
        assertTrue("headline should name the first task: $line", line!!.contains("بنزّل الملف"))
        assertTrue("headline should show progress: $line", line.contains("1 من 3"))
        assertTrue("headline should count the rest: $line", line.contains("و1 كمان"))
        assertEquals(2, EdjoTasks.active().size)
    }

    @Test
    fun finishedTasksLeaveTheHeadlineButStayInTheList() {
        val c = ctx()
        EdjoTasks.upsert(c, EdjoTask(id = "c", title = "خلص", state = "done"))
        assertNull(EdjoTasks.headline())
        assertTrue(EdjoTasks.list().any { it.id == "c" })
    }

    @Test
    fun cancelOnlyWorksOnAnActiveCancellableTask() {
        val c = ctx()
        EdjoTasks.upsert(c, EdjoTask(id = "d", title = "شغال", state = "running", cancellable = true))
        assertTrue(EdjoTasks.cancel(c, "d"))
        assertEquals("cancelled", EdjoTasks.get("d")!!.state)
        assertFalse("a cancelled task cannot be cancelled twice", EdjoTasks.cancel(c, "d"))

        EdjoTasks.upsert(c, EdjoTask(id = "e", title = "مش بيتلغي", state = "running", cancellable = false))
        assertFalse(EdjoTasks.cancel(c, "e"))
        assertEquals("running", EdjoTasks.get("e")!!.state)
    }

    @Test
    fun aTaskSurvivesTheJsonRoundTrip() {
        val t = EdjoTask(id = "f", title = "رفع", state = "queued", step = 2, total = 5,
            label = "برفع", spokenSummary = "خلصت", createdAt = 10L, updatedAt = 20L, cancellable = false)
        val back = EdjoTasks.fromJson(EdjoTasks.toJson(t))
        assertEquals(t, back)
    }

    @Test
    fun timingRecordsTheFirstSoundOnlyOnce() {
        val t = EdjoTiming.start("turn-1", micStopAt = 1_000L)
        EdjoTiming.firstAudio("turn-1", at = 1_600L, filler = true)
        EdjoTiming.firstAudio("turn-1", at = 1_900L)
        EdjoTiming.firstSentence("turn-1", at = 1_950L)
        EdjoTiming.done("turn-1", at = 3_000L)
        assertEquals(600L, t.firstAudioMs())
        assertTrue("the filler flag stays", t.fillerUsed)
        assertEquals(950L, t.firstSentenceMs())
        assertEquals(2_000L, t.totalMs())
    }

    @Test
    fun timingKeepsOnlyTheLastTwentyTurns() {
        repeat(25) { i -> EdjoTiming.start("turn-$i", micStopAt = i.toLong()) }
        val recent = EdjoTiming.recent()
        assertEquals(20, recent.size)
        assertEquals("turn-24", recent.last().turnId)
        assertFalse(recent.any { it.turnId == "turn-4" })
    }
}
