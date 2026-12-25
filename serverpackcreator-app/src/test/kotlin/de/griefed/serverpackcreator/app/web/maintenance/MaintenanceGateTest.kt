/* Copyright (C) 2026 Griefed
 *
 * This library is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 2.1 of the License, or (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public
 * License along with this library; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301
 * USA
 *
 * The full license can be found at https:github.com/Griefed/ServerPackCreator/blob/main/LICENSE
 */
package de.griefed.serverpackcreator.app.web.maintenance

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.assertTimeoutPreemptively
import java.time.Duration
import java.util.Optional
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * [MaintenanceGate]: work runs only while the gate is open, and closing it waits, within a bound, for work already
 * inside. Real threads, because waiting is the behaviour under test; every wait here is bounded, so a broken gate
 * fails instead of hanging the suite.
 */
class MaintenanceGateTest {
    private val gate = MaintenanceGate()
    private val pool = Executors.newCachedThreadPool()

    @AfterEach
    fun stopThreads() {
        pool.shutdownNow()
    }

    @Test
    fun workRunsWhileTheGateIsOpen() {
        assertEquals("ran", gate.runUnlessClosed { "ran" })
        assertFalse(gate.isClosed)
    }

    @Test
    fun theGateReportsMaintenanceOnlyWhileItRuns() {
        assertEquals(true, gate.closeFor(Duration.ofSeconds(1)) { gate.isClosed })
        assertFalse(gate.isClosed, "the gate must reopen once maintenance is done")
    }

    @Test
    fun workArrivingDuringMaintenanceIsRefusedAndNeverRuns() {
        val ran = AtomicBoolean(false)

        val inner = gate.closeFor(Duration.ofSeconds(1)) {
            Optional.ofNullable(gate.runUnlessClosed { ran.set(true); "ran" })
        }

        assertEquals(Optional.empty<String>(), inner, "work was admitted while maintenance held the gate")
        assertFalse(ran.get())
    }

    @Test
    fun closingWaitsForWorkAlreadyInsideAndClosesAtOnce() {
        val inside = CountDownLatch(1)
        val release = CountDownLatch(1)
        val work = pool.submit<String?> {
            gate.runUnlessClosed {
                inside.countDown()
                release.await(10, TimeUnit.SECONDS)
                "done"
            }
        }
        assertTrue(inside.await(5, TimeUnit.SECONDS))

        val started = CountDownLatch(1)
        val drainedSeen = AtomicReference<Boolean>()
        val maintenance = pool.submit<String?> {
            gate.closeFor(Duration.ofSeconds(10)) { drained ->
                drainedSeen.set(drained)
                started.countDown()
                "maintained"
            }
        }

        assertFalse(started.await(300, TimeUnit.MILLISECONDS), "maintenance started while work was still inside")
        assertTrue(gate.isClosed, "the gate must refuse new work while it waits, not only once maintenance starts")
        release.countDown()
        assertTrue(started.await(5, TimeUnit.SECONDS), "maintenance never started after the work left")
        assertEquals(true, drainedSeen.get())
        assertEquals("done", work.get(5, TimeUnit.SECONDS))
        assertEquals("maintained", maintenance.get(5, TimeUnit.SECONDS))
    }

    @Test
    fun closingStopsWaitingAtTheBoundAndSaysSo() {
        val inside = CountDownLatch(1)
        val release = CountDownLatch(1)
        pool.submit<String?> {
            gate.runUnlessClosed {
                inside.countDown()
                release.await(10, TimeUnit.SECONDS)
                "done"
            }
        }
        assertTrue(inside.await(5, TimeUnit.SECONDS))

        val drained = assertTimeoutPreemptively(Duration.ofSeconds(5)) {
            gate.closeFor(Duration.ofMillis(200)) { drained -> drained }
        }

        assertEquals(false, drained, "maintenance must be told that work was still inside when the wait ran out")
        release.countDown()
    }

    @Test
    fun aSecondMaintenanceIsRefusedWhileTheFirstHoldsTheGate() {
        val nested = gate.closeFor(Duration.ofSeconds(1)) {
            Optional.ofNullable(gate.closeFor(Duration.ofSeconds(1)) { "second" })
        }

        assertEquals(Optional.empty<String>(), nested, "two maintenance tasks overlapped")
    }

    @Test
    fun theGateReopensWhenMaintenanceFails() {
        assertThrows<IllegalStateException> {
            gate.closeFor(Duration.ofSeconds(1)) { throw IllegalStateException("maintenance failed") }
        }

        assertFalse(gate.isClosed)
        assertEquals("ran", gate.runUnlessClosed { "ran" })
    }

    @Test
    fun workThatFailsStillLeavesTheGate() {
        assertThrows<IllegalStateException> {
            gate.runUnlessClosed { throw IllegalStateException("work failed") }
        }

        val drained = assertTimeoutPreemptively(Duration.ofSeconds(5)) {
            gate.closeFor(Duration.ofMillis(200)) { drained -> drained }
        }
        assertEquals(true, drained, "failed work was still counted as inside, so every later closing waits it out")
    }

    /**
     * Many callers race two closers. Whenever a closer reports the gate drained, nothing runs for as long as its
     * maintenance does and no second maintenance overlaps it; every caller is either refused without its body
     * running or admitted with its body run once, and the count of work inside returns to zero.
     */
    @Test
    fun manyCallersRacingTheClosersNeverRunInsideMaintenanceAndAreAllAccountedFor() {
        val callerCount = 16
        val maintenanceTarget = 100
        val running = AtomicInteger(0)
        val bodiesRun = AtomicLong(0)
        val admitted = AtomicLong(0)
        val refused = AtomicLong(0)
        val maintaining = AtomicInteger(0)
        val maintenancesRun = AtomicInteger(0)
        val violations = ConcurrentLinkedQueue<String>()
        val stop = AtomicBoolean(false)
        val go = CountDownLatch(1)

        val callers = (1..callerCount).map {
            pool.submit {
                go.await()
                while (!stop.get()) {
                    val result = gate.runUnlessClosed {
                        running.incrementAndGet()
                        bodiesRun.incrementAndGet()
                        Thread.sleep(0, 100_000)
                        running.decrementAndGet()
                        "ran"
                    }
                    if (result == null) refused.incrementAndGet() else admitted.incrementAndGet()
                }
            }
        }
        val closers = (1..2).map {
            pool.submit {
                go.await()
                while (!stop.get()) {
                    // Far longer than any body takes: under a loaded suite a caller inside can go unscheduled for seconds,
                    // and only a gate that never drains may fail this.
                    gate.closeFor(Duration.ofSeconds(20)) { drained ->
                        if (maintaining.incrementAndGet() != 1) {
                            violations += "two maintenance tasks overlapped"
                        }
                        if (!drained) {
                            violations += "the gate reported work inside after a twenty-second wait"
                        }
                        repeat(5) {
                            if (running.get() != 0) {
                                violations += "work ran while maintenance held the gate"
                            }
                            Thread.sleep(0, 200_000)
                        }
                        maintaining.decrementAndGet()
                        maintenancesRun.incrementAndGet()
                    }
                    Thread.sleep(0, 100_000)
                }
            }
        }

        assertTimeoutPreemptively(Duration.ofSeconds(60)) {
            go.countDown()
            while (maintenancesRun.get() < maintenanceTarget && violations.isEmpty()) {
                Thread.sleep(5)
            }
            stop.set(true)
            (callers + closers).forEach { it.get() }
        }

        assertEquals(emptyList<String>(), violations.distinct())
        assertTrue(admitted.get() > 0 && refused.get() > 0, "the race never happened: ${admitted.get()} admitted, ${refused.get()} refused")
        assertEquals(admitted.get(), bodiesRun.get(), "a caller was lost, or a refused one ran")
        assertEquals(true, gate.closeFor(Duration.ofSeconds(1)) { drained -> drained }, "work was still counted inside")
        assertNotNull(gate.runUnlessClosed { "ran" }, "the gate stayed closed")
    }
}
