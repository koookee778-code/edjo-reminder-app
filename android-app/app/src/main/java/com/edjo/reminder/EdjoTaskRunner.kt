package com.edjo.reminder

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/**
 * The one place that decides how much Edjo works on at once.
 *
 * Mido's rule: two jobs at a time, no more, and the same ceiling covers both kinds —
 * - a short job is a coroutine, because it lives inside a screen and dies with it;
 * - a long job is WorkManager work, because it has to survive the app being closed (a download
 *   that has to finish tonight cannot depend on a screen staying open).
 *
 * The decision is [route], a pure function, so the rule is testable without a phone. The counter
 * is shared: a long job holds a slot from the moment it is handed to WorkManager until its worker
 * finishes, so two downloads plus a chat job cannot all run at once.
 */
object EdjoTaskRunner {

    /** Mido's ceiling, for both kinds together. */
    const val MAX_AT_ONCE = 2

    enum class Route { RUN_NOW, QUEUE, WORK_MANAGER }

    private val running = AtomicInteger(0)
    private val waiting = ArrayDeque<Pair<String, suspend () -> Unit>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * What to do with a job right now.
     *
     * A long job always goes to WorkManager, but it still has to take a slot: if both slots are
     * busy it waits its turn in the same line as the short jobs, so the ceiling holds.
     */
    fun route(longRunning: Boolean, running: Int): Route = when {
        running >= MAX_AT_ONCE -> Route.QUEUE
        longRunning -> Route.WORK_MANAGER
        else -> Route.RUN_NOW
    }

    fun runningCount(): Int = running.get()

    @Synchronized
    fun queuedCount(): Int = waiting.size

    /** A short job: run it now if there is room, otherwise keep it in line, in order. */
    @Synchronized
    fun submitShort(id: String, body: suspend () -> Unit) {
        when (route(longRunning = false, running = running.get())) {
            Route.RUN_NOW -> start(id, body)
            else -> waiting.addLast(id to body)
        }
    }

    private fun start(id: String, body: suspend () -> Unit) {
        running.incrementAndGet()
        scope.launch {
            try {
                body()
            } catch (t: Throwable) {
                android.util.Log.i("EdjoTaskRunner", "job $id failed: ${t.message}")
            } finally {
                finishOne()
            }
        }
    }

    private fun finishOne() {
        running.decrementAndGet()
        val next = synchronized(this) {
            if (running.get() >= MAX_AT_ONCE) null else waiting.removeFirstOrNull()
        }
        if (next != null) start(next.first, next.second)
    }

    /**
     * A long job: something that has to keep going after the screen is gone. The caller brings the
     * request, so this stays the admission desk and not a second job engine.
     *
     * Note what is deliberately *not* here: downloads. They already go through Android's
     * DownloadManager, which survives the app being closed, so wrapping them in WorkManager would
     * be two mechanisms doing one job. This is for the long agent tasks that arrive with the
     * server's task loop.
     */
    @Synchronized
    fun submitLong(ctx: Context, uniqueName: String, request: OneTimeWorkRequest) {
        if (route(longRunning = true, running = running.get()) == Route.QUEUE) {
            waiting.addLast(uniqueName to { handToWorkManager(ctx, uniqueName, request) })
            return
        }
        handToWorkManager(ctx, uniqueName, request)
    }

    private fun handToWorkManager(ctx: Context, uniqueName: String, request: OneTimeWorkRequest) {
        running.incrementAndGet()
        WorkManager.getInstance(ctx.applicationContext)
            .enqueueUniqueWork(uniqueName, ExistingWorkPolicy.KEEP, request)
    }

    /** Called by whichever worker finished, so its slot goes back to the line. */
    fun releaseLongJob() {
        finishOne()
    }

    /** Test seam: the counter and the line are process-wide. */
    @Synchronized
    fun resetForTests() {
        running.set(0)
        waiting.clear()
    }
}
