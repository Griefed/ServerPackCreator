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
package de.griefed.serverpackcreator.app.web.scan

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.core.io.FileSystemResource
import java.io.File
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The capacity measurement's own mechanics, without a real clamd: a level really has that many scans in flight and runs a
 * fixed number of them, a failure ends the level and the fixture's climb, and the summary reads the samples as they are.
 */
class ScanCapacityMeasurementTest {

    @TempDir
    lateinit var tempDir: File

    private fun fixture(name: String) = File(tempDir, name).apply { writeBytes(ByteArray(4096)) }

    /** A level deadline none of these scans comes near. */
    private val deadline: Duration = Duration.ofMinutes(1)

    /** Every scan of a level waits for the whole level to be in flight, so a run with fewer at once fails on the barrier. */
    @Test
    fun aLevelHasThatManyScansInFlightAndEachWorkerRunsItsRounds() {
        for (level in listOf(1, 3)) {
            val inFlight = CyclicBarrier(level)
            val scanned = AtomicInteger()
            val scanner = FileScanner {
                inFlight.await(10, TimeUnit.SECONDS)
                scanned.incrementAndGet()
                ScanOutcome.Clean
            }

            val result = ScanCapacityMeasurement(scanner, listOf(level), rounds = 2, levelDeadline = deadline).measure(listOf(fixture("pack.zip")))

            assertEquals(mapOf("Clean" to level * 2), result.single().outcomes, "level $level")
            assertEquals(level * 2, scanned.get(), "level $level")
        }
    }

    /**
     * A measurement refuses what it could not summarise or compare: no round, no level or a level under one leaves a level
     * without a scan, and levels that do not climb, each once, would take a contended scan as a fixture's first, the
     * baseline the cache check compares with.
     */
    @Test
    fun aMeasurementRefusesRoundsAndLevelsItCannotSummariseOrCompare() {
        val scanner = FileScanner { ScanOutcome.Clean }
        for ((levels, rounds) in listOf(
            listOf(1, 2) to 0,
            emptyList<Int>() to 2,
            listOf(0, 1) to 2,
            listOf(2, 1) to 2,
            listOf(1, 1, 2) to 2
        )) {
            assertThrows(IllegalArgumentException::class.java, { ScanCapacityMeasurement(scanner, levels, rounds, deadline) }, "levels $levels, rounds $rounds")
        }
        assertEquals(listOf(1, 2), ScanCapacityMeasurement(scanner, listOf(1, 2), 1, deadline).measure(listOf(fixture("pack.zip"))).map { it.level })
    }

    /** A failed scan starts no further one at its level, and no higher level runs for that fixture. */
    @Test
    fun aFailureEndsTheLevelAndTheFixturesClimb() {
        val scanner = FileScanner { ScanOutcome.Unavailable("clamd did not finish within PT15M") }

        val result = ScanCapacityMeasurement(scanner, listOf(2, 4), rounds = 3, levelDeadline = deadline).measure(listOf(fixture("pack.zip")))

        assertEquals(listOf(2), result.map { it.level })
        assertTrue(result.single().scans in 1..2, "scans: ${result.single().scans}")
        assertEquals(setOf("Unavailable"), result.single().outcomes.keys)
    }

    /** The next fixture climbs from the first level again, whatever the one before it reached. */
    @Test
    fun eachFixtureClimbsOnItsOwn() {
        val failingScans = AtomicInteger()
        val scanner = FileScanner { upload ->
            val failing = (upload as FileSystemResource).filename == "failing.zip"
            if (failing && failingScans.incrementAndGet() > 2) ScanOutcome.NotScannable("Heuristics.Limits.Exceeded.MaxScanTime")
            else ScanOutcome.Clean
        }

        val result = ScanCapacityMeasurement(scanner, listOf(1, 2, 4), rounds = 2, levelDeadline = deadline)
            .measure(listOf(fixture("failing.zip"), fixture("fine.zip")))

        assertEquals(
            listOf("failing.zip" to 1, "failing.zip" to 2, "fine.zip" to 1, "fine.zip" to 2, "fine.zip" to 4),
            result.map { it.fixture to it.level }
        )
    }

    /** Through the webservice's own scanner and client, against a fake clamd that answers every stream clean. */
    @Test
    fun theWebservicesScannerIsWhatItMeasures() {
        FakeClamd().use { clamd ->
            clamd.behaviour = FakeClamd.Behaviour.Reply("stream: OK")
            val scanner = UploadScanner(true, ClamdClient("127.0.0.1", clamd.port, Duration.ofSeconds(5)), 2, Duration.ofSeconds(5))

            val result = ScanCapacityMeasurement(scanner, listOf(1, 2), rounds = 2, levelDeadline = deadline).measure(listOf(fixture("pack.zip")))

            assertEquals(listOf(mapOf("Clean" to 2), mapOf("Clean" to 4)), result.map { it.outcomes })
            assertEquals(6, clamd.connections.get())
        }
    }

    /** A repeat a tenth as long as the fixture's first scan is read as clamd's clean-file cache answering it. */
    @Test
    fun aRepeatFarFasterThanTheFirstScanIsReadAsAnsweredFromTheCache() {
        val first = CapacitySample("pack.zip", 1, 1, 25_700, "Clean", "")
        val cached = first.copy(millis = 100)
        val scanned = first.copy(millis = 24_000)

        assertEquals(listOf(cached), answeredFromCache(listOf(first, cached, scanned), first.millis))
    }

    @Test
    fun theSummaryReadsTheSamplesAsTheyAre() {
        val tenMebibytes = 10L * 1024 * 1024
        val samples = (1..20).map { second -> CapacitySample("pack.zip", tenMebibytes, 4, second * 1000L, "Clean", "") }

        val level = CapacityLevel.of(samples, wallMillis = 50_000)

        assertEquals(20, level.scans)
        assertEquals(10_000, level.p50Millis)
        assertEquals(19_000, level.p95Millis)
        assertEquals(20_000, level.maxMillis)
        assertEquals(4.0, level.mebibytesPerSecond, 1e-9)
        assertEquals(mapOf("Clean" to 20), level.outcomes)
    }

    /** Percentiles are nearest-rank, the smallest scan time at least that share of the level's scans took at most. */
    @Test
    fun theSummaryTakesItsPercentilesByNearestRankForAnyNumberOfScans() {
        for ((scans, p50AndP95) in listOf(1 to (1 to 1), 2 to (1 to 2), 3 to (2 to 3), 7 to (4 to 7))) {
            val samples = (scans downTo 1).map { second -> CapacitySample("pack.zip", 1, 1, second * 1000L, "Clean", "") }

            val level = CapacityLevel.of(samples, wallMillis = 10_000)

            assertEquals(p50AndP95.first * 1000L to p50AndP95.second * 1000L, level.p50Millis to level.p95Millis, "$scans scans")
        }
    }

    /** A scan that did not come back clean scanned nothing the throughput may count. */
    @Test
    fun theThroughputCountsOnlyTheBytesOfCleanScans() {
        val tenMebibytes = 10L * 1024 * 1024
        val samples = listOf(
            CapacitySample("pack.zip", tenMebibytes, 2, 1_000, "Clean", ""),
            CapacitySample("pack.zip", tenMebibytes, 2, 900, "Unavailable", "clamd did not finish within PT15M")
        )

        assertEquals(10.0, CapacityLevel.of(samples, wallMillis = 1_000).mebibytesPerSecond, 1e-9)
    }

    /**
     * A level still running past its deadline, which the scanner's own timeout should never allow, ends the measurement
     * with the level's scans interrupted, rather than waiting for good.
     */
    @Test
    fun aLevelThatOutlastsItsDeadlineEndsTheMeasurement() {
        val interrupted = CountDownLatch(1)
        val scanner = FileScanner {
            try {
                Thread.sleep(5_000)
                ScanOutcome.Clean
            } catch (_: InterruptedException) {
                interrupted.countDown()
                ScanOutcome.Unavailable("interrupted")
            }
        }

        val failure = assertThrows(IllegalStateException::class.java) {
            ScanCapacityMeasurement(scanner, listOf(1), 1, Duration.ofMillis(200)).measure(listOf(fixture("pack.zip")))
        }

        assertTrue(failure.message.orEmpty().contains("PT0.2S"), failure.message)
        assertTrue(interrupted.await(5, TimeUnit.SECONDS), "the level's scan was not interrupted")
    }

    /** A read that fails, in whatever way, is recorded as no answer, and the sampling goes on. */
    @Test
    fun theStatsSamplerRecordsAFailedReadAndSamplesOn() {
        val stats = File(tempDir, "stats.txt")
        val reads = AtomicInteger()
        val sampler = Thread {
            sampleEvery(Duration.ofMillis(10), stats) {
                if (reads.incrementAndGet() == 1) throw IllegalStateException("clamd answered nonsense") else "POOLS: 1"
            }
        }.apply { isDaemon = true; start() }

        val until = System.nanoTime() + Duration.ofSeconds(5).toNanos()
        while (!(stats.isFile && stats.readLines().size >= 2)) {
            assertTrue(System.nanoTime() < until && sampler.isAlive, "the sampler stopped: ${if (stats.isFile) stats.readLines() else "no file"}")
            Thread.sleep(10)
        }
        sampler.interrupt()

        val lines = stats.readLines()
        assertTrue(lines[0].endsWith("\tno answer: clamd answered nonsense"), lines[0])
        assertTrue(lines[1].endsWith("\tPOOLS: 1"), lines[1])
    }

    /** An interrupted read is the run ending, so the sampler stops instead of sampling on. */
    @Test
    fun theStatsSamplerEndsWhenItsReadIsInterrupted() {
        val stats = File(tempDir, "interrupted-stats.txt")
        val sampler = Thread { sampleEvery(Duration.ofMillis(10), stats) { throw InterruptedException("the run is over") } }
            .apply { isDaemon = true; start() }

        sampler.join(2_000)

        assertTrue(!sampler.isAlive, "the sampler samples on after an interrupted read")
    }

    /** A measurement interrupted while it waits for a level interrupts that level's scans rather than leave them running. */
    @Test
    fun aMeasurementInterruptedWhileItWaitsInterruptsItsScans() {
        val started = CountDownLatch(1)
        val interrupted = CountDownLatch(1)
        val scanner = FileScanner {
            started.countDown()
            try {
                Thread.sleep(5_000)
                ScanOutcome.Clean
            } catch (_: InterruptedException) {
                interrupted.countDown()
                ScanOutcome.Unavailable("interrupted")
            }
        }
        val measuring = Thread {
            val _ = runCatching { ScanCapacityMeasurement(scanner, listOf(1), 1, deadline).measure(listOf(fixture("pack.zip"))) }
        }.apply { isDaemon = true; start() }
        assertTrue(started.await(5, TimeUnit.SECONDS), "the scan never started")

        measuring.interrupt()

        assertTrue(interrupted.await(2, TimeUnit.SECONDS), "the level's scan runs on after the measurement was interrupted")
    }

    /** A level no scan of which finished, every worker having died, has nothing to summarise and says so. */
    @Test
    fun aLevelWithoutAFinishedScanSaysSo() {
        val failure = assertThrows(IllegalStateException::class.java) { CapacityLevel.of(emptyList(), wallMillis = 1_000) }

        assertTrue(failure.message.orEmpty().contains("No scan"), failure.message)
    }
}
