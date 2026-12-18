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

import org.springframework.core.io.FileSystemResource
import java.io.File
import java.time.Duration
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.ceil

/** One scan of a capacity measurement: the fixture, the level it ran at, how long it took and what it came to. */
internal data class CapacitySample(
    val fixture: String,
    val bytes: Long,
    val level: Int,
    val millis: Long,
    /**
     * `Clean`, `Threat`, `NotScannable`, `IncompleteVerdict`, `UnrecognisedVerdict` or `Unavailable`, or `Error` when the
     * scan threw.
     */
    val outcome: String,
    /** The signature, reason or exception message behind [outcome], empty for a clean scan. */
    val detail: String
) {
    /** The outcome of a scan that came back clean. */
    companion object {
        const val CLEAN = "Clean"
    }
}

/** One fixture at one concurrency level: how many scans ran, how long they took and what they came to. */
internal data class CapacityLevel(
    val fixture: String,
    val bytes: Long,
    val level: Int,
    val scans: Int,
    val p50Millis: Long,
    val p95Millis: Long,
    val maxMillis: Long,
    /** The clean scans' bytes over the time from the level's start to its last scan's end. */
    val mebibytesPerSecond: Double,
    val outcomes: Map<String, Int>
) {
    /** Summarising a level's samples. */
    companion object {
        private const val MEBIBYTE = 1024.0 * 1024.0

        /** The level [samples] were taken at, which ran for [wallMillis]; percentiles are nearest-rank. */
        fun of(samples: List<CapacitySample>, wallMillis: Long): CapacityLevel {
            check(samples.isNotEmpty()) { "No scan of the level finished, so there is nothing to summarise." }
            val first = samples.first()
            val sorted = samples.map { it.millis }.sorted()
            fun rank(share: Double) = sorted[(ceil(share * sorted.size).toInt() - 1).coerceIn(sorted.indices)]
            return CapacityLevel(
                fixture = first.fixture,
                bytes = first.bytes,
                level = first.level,
                scans = samples.size,
                p50Millis = rank(0.50),
                p95Millis = rank(0.95),
                maxMillis = sorted.last(),
                mebibytesPerSecond = samples.filter { it.outcome == CapacitySample.CLEAN }.sumOf { it.bytes } / MEBIBYTE /
                        (wallMillis.coerceAtLeast(1) / 1000.0),
                outcomes = samples.groupingBy { it.outcome }.eachCount()
            )
        }
    }
}

/**
 * The scans among [samples] that clamd most likely answered from its clean-file cache: those under a tenth of
 * [firstMillis], the fixture's first scan. With the cache on, every repeat of a fixture is answered from it, so a run
 * would measure the cache instead of the scan.
 */
internal fun answeredFromCache(samples: List<CapacitySample>, firstMillis: Long): List<CapacitySample> =
    samples.filter { it.millis * 10 < firstMillis }

/**
 * Scans each fixture at each concurrency level through [scanner]: as many workers as the level, [rounds] scans each. A
 * level starts no further scan once one did not come back clean, and a fixture climbs no higher once a level did not,
 * because a scan that timed out or ran into clamd's `MaxScanTime` only gets slower with more beside it. A run is
 * bounded by that: at most `level × rounds` scans per level, each within the scanner's own timeout, and a level that
 * runs past [levelDeadline] ends the measurement. The levels climb, each once, since a fixture's first scan, at its lowest
 * level, is the uncontended baseline the cache check compares with.
 */
internal class ScanCapacityMeasurement(
    private val scanner: FileScanner,
    private val levels: List<Int>,
    private val rounds: Int,
    private val levelDeadline: Duration
) {

    init {
        require(rounds >= 1) { "A measurement needs at least one round per worker: $rounds" }
        require(levels.isNotEmpty() && levels.all { it >= 1 }) { "A measurement needs levels of at least one scan: $levels" }
        require(levels.zipWithNext().all { (lower, higher) -> lower < higher }) { "The levels must climb, each once: $levels" }
    }

    /** Every level each of [fixtures] reached, in order; [onLevel] receives each with its samples as soon as it ends. */
    fun measure(
        fixtures: List<File>,
        onLevel: (CapacityLevel, List<CapacitySample>) -> Unit = { _, _ -> }
    ): List<CapacityLevel> {
        val reached = mutableListOf<CapacityLevel>()
        for (fixture in fixtures) {
            for (level in levels) {
                val (samples, summary) = run(fixture, level)
                reached += summary
                onLevel(summary, samples)
                if (summary.outcomes.keys != setOf(CapacitySample.CLEAN)) {
                    break
                }
            }
        }
        return reached
    }

    private fun run(fixture: File, level: Int): Pair<List<CapacitySample>, CapacityLevel> {
        val samples = Collections.synchronizedList(mutableListOf<CapacitySample>())
        val failed = AtomicBoolean(false)
        val workers = Executors.newFixedThreadPool(level)
        val started = System.nanoTime()
        repeat(level) {
            workers.execute {
                repeat(rounds) {
                    if (!failed.get()) {
                        val sample = scan(fixture, level)
                        samples += sample
                        if (sample.outcome != CapacitySample.CLEAN) {
                            failed.set(true)
                        }
                    }
                }
            }
        }
        workers.shutdown()
        try {
            if (!workers.awaitTermination(levelDeadline.toNanos(), TimeUnit.NANOSECONDS)) {
                throw IllegalStateException("Level $level of ${fixture.name} ran past $levelDeadline, so its scans were interrupted.")
            }
        } finally {
            // A level that ended has nothing left to stop; one that did not, past its deadline or interrupted, does.
            workers.shutdownNow()
        }
        val taken = samples.toList()
        return taken to CapacityLevel.of(taken, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started))
    }

    private fun scan(fixture: File, level: Int): CapacitySample {
        val started = System.nanoTime()
        val (outcome, detail) = try {
            when (val found = scanner.scan(FileSystemResource(fixture))) {
                ScanOutcome.Clean -> CapacitySample.CLEAN to ""
                is ScanOutcome.Threat -> "Threat" to found.signature
                is ScanOutcome.NotScannable -> "NotScannable" to found.reason
                is ScanOutcome.IncompleteVerdict -> "IncompleteVerdict" to found.reason
                is ScanOutcome.UnrecognisedVerdict -> "UnrecognisedVerdict" to found.reason
                is ScanOutcome.Unavailable -> "Unavailable" to found.reason
            }
        } catch (failure: Exception) {
            // A measurement records a failed scan as a sample rather than losing the level's other samples.
            "Error" to (failure.message ?: failure.javaClass.simpleName)
        }
        val millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
        return CapacitySample(fixture.name, fixture.length(), level, millis, outcome, detail)
    }
}

/**
 * Appends what [read] answers to [file] every [interval] until interrupted, after the seconds since it began. A read that
 * fails is recorded as no answer, so one failure never ends the sampling; an interrupted read ends it.
 */
internal fun sampleEvery(interval: Duration, file: File, read: () -> String) {
    val started = System.nanoTime()
    while (!Thread.currentThread().isInterrupted) {
        val reply = try {
            read().replace("\n", " | ")
        } catch (_: InterruptedException) {
            return
        } catch (failure: Exception) {
            "no answer: ${failure.message ?: failure.javaClass.simpleName}"
        }
        file.appendText("${TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started)}s\t$reply\n")
        try {
            Thread.sleep(interval.toMillis())
        } catch (_: InterruptedException) {
            return
        }
    }
}
