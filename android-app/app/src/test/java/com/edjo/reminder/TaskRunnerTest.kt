package com.edjo.reminder

import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** The cap is the point: two at a time, and a long job takes a slot like everything else. */
class TaskRunnerTest {

    @Before
    fun fresh() = EdjoTaskRunner.resetForTests()

    @Test
    fun theCeilingIsTwoForBothKinds() {
        assertEquals(EdjoTaskRunner.Route.RUN_NOW, EdjoTaskRunner.route(longRunning = false, running = 0))
        assertEquals(EdjoTaskRunner.Route.RUN_NOW, EdjoTaskRunner.route(longRunning = false, running = 1))
        assertEquals(EdjoTaskRunner.Route.QUEUE, EdjoTaskRunner.route(longRunning = false, running = 2))
        assertEquals(EdjoTaskRunner.Route.WORK_MANAGER, EdjoTaskRunner.route(longRunning = true, running = 1))
        assertEquals(
            "a long job cannot jump the ceiling either",
            EdjoTaskRunner.Route.QUEUE,
            EdjoTaskRunner.route(longRunning = true, running = 2)
        )
    }

    /** Polls a condition for up to five seconds: a slow machine must not decide the result. */
    private fun awaitUntil(what: String, timeoutMs: Long = 5_000, check: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (check()) return
            Thread.sleep(20)
        }
        throw AssertionError("timed out after ${timeoutMs}ms waiting for: $what")
    }

    @Test
    fun aThirdJobWaitsInLineAndThenRuns() {
        val gate = CountDownLatch(1)
        val started = AtomicInteger(0)
        val finished = AtomicInteger(0)

        EdjoTaskRunner.submitShort("a") { started.incrementAndGet(); gate.await(5, TimeUnit.SECONDS); finished.incrementAndGet() }
        EdjoTaskRunner.submitShort("b") { started.incrementAndGet(); gate.await(5, TimeUnit.SECONDS); finished.incrementAndGet() }
        EdjoTaskRunner.submitShort("c") { started.incrementAndGet(); finished.incrementAndGet() }

        // Wait for the state instead of guessing how long a loaded CI runner needs: the
        // assertion is the same, it just stops racing the scheduler.
        awaitUntil("two jobs started") { started.get() == 2 }
        assertEquals("only two may start", 2, started.get())
        assertEquals("the third must be waiting", 1, EdjoTaskRunner.queuedCount())

        gate.countDown()
        awaitUntil("the third job ran") { started.get() == 3 }
        assertEquals("the third runs once a slot is free", 3, started.get())
        assertEquals(0, EdjoTaskRunner.queuedCount())
        assertEquals("and every slot is given back", 0, EdjoTaskRunner.runningCount())
    }
}
