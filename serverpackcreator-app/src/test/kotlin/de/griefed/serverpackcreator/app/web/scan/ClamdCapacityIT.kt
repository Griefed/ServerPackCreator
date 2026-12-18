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

import de.griefed.serverpackcreator.api.settings.WebserviceConfig
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.time.Duration
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * How long a real clamd takes to scan fixed fixtures at fixed concurrency levels, through the webservice's own
 * [UploadScanner] and [ClamdClient]. Runs only when `SPC_MEASURE_CLAMD` names that clamd as `host:port`; nobody supplies
 * it in CI. `SPC_MEASURE_FIXTURES` lists the archives to scan, comma-separated. Optional: `SPC_MEASURE_LEVELS`, climbing
 * (default `1,2`), `SPC_MEASURE_ROUNDS` scans per worker and level, at least one (default 2), `SPC_MEASURE_TIMEOUT_SECONDS` per scan (default
 * 900, the shipped `timeout-seconds`), and `SPC_MEASURE_OUT`, where the results go (default `build/clamd-capacity`).
 * `claude-docs/SCAN-CAPACITY.md` has the procedure, the host facts to record beside the results, and how to read them.
 *
 * It writes `fixtures.tsv` (name, bytes, SHA-256), `levels.csv`, `scans.csv`, and `stats.txt`, clamd's own `STATS`
 * every ten seconds, kept as clamd wrote it because its format is not stable between releases. It stops at the first
 * level clamd answered from its clean-file cache, because the measured clamd has to run with `DisableCache yes`: every
 * scan after a fixture's first would otherwise be a cache hit.
 */
@EnabledIfEnvironmentVariable(named = "SPC_MEASURE_CLAMD", matches = "[^:]+:\\d+")
class ClamdCapacityIT {

    private fun setting(name: String, default: String) = System.getenv(name)?.takeIf { it.isNotBlank() } ?: default

    @Test
    fun measure() {
        val address = setting("SPC_MEASURE_CLAMD", "")
        val host = address.substringBeforeLast(':')
        val port = address.substringAfterLast(':').toInt()
        val fixtures = setting("SPC_MEASURE_FIXTURES", "").split(',').filter { it.isNotBlank() }.map { File(it.trim()) }
        require(fixtures.isNotEmpty() && fixtures.all { it.isFile }) { "SPC_MEASURE_FIXTURES names no archive: $fixtures" }
        val levels = setting("SPC_MEASURE_LEVELS", "1,2").split(',').map { it.trim().toInt() }
        require(levels.all { it in 1..WebserviceConfig.MAX_SCAN_CONCURRENCY }) { "levels outside 1..64: $levels" }
        val rounds = setting("SPC_MEASURE_ROUNDS", "2").toInt()
        val timeout = Duration.ofSeconds(setting("SPC_MEASURE_TIMEOUT_SECONDS", "900").toLong())
        val out = File(setting("SPC_MEASURE_OUT", "build/clamd-capacity")).apply { mkdirs() }

        File(out, "fixtures.tsv").writeText(fixtures.joinToString("") { "${it.name}\t${it.length()}\t${sha256(it)}\n" })
        println(
            "Measuring clamd at $address: ${fixtures.size} fixture(s), levels $levels, $rounds round(s) per worker. " +
                    "At most ${fixtures.size * levels.size * rounds * timeout.seconds} s; results in ${out.absolutePath}"
        )
        val levelsCsv = File(out, "levels.csv").apply { writeText("fixture,bytes,level,scans,p50_s,p95_s,max_s,mib_per_s,outcomes\n") }
        val scansCsv = File(out, "scans.csv").apply { writeText("fixture,level,seconds,outcome,detail\n") }
        val scanner = UploadScanner(true, ClamdClient(host, port, timeout), levels.max(), Duration.ofSeconds(5))
        val firstScans = mutableMapOf<String, Long>()
        val sampler = Thread { sampleStats(host, port, File(out, "stats.txt")) }.apply { isDaemon = true; start() }
        try {
            ScanCapacityMeasurement(scanner, levels, rounds).measure(fixtures) { level, samples ->
                levelsCsv.appendText(
                    listOf(
                        level.fixture, level.bytes, level.level, level.scans, seconds(level.p50Millis),
                        seconds(level.p95Millis), seconds(level.maxMillis), "%.2f".format(Locale.ROOT, level.mebibytesPerSecond),
                        level.outcomes.entries.joinToString(";") { "${it.key}=${it.value}" }
                    ).joinToString(",", postfix = "\n")
                )
                scansCsv.appendText(samples.joinToString("") {
                    "${it.fixture},${it.level},${seconds(it.millis)},${it.outcome},\"${it.detail.replace("\"", "\"\"")}\"\n"
                })
                println("${level.fixture} at ${level.level}: ${level.scans} scans, p95 ${seconds(level.p95Millis)} s, ${level.outcomes}")
                val first = firstScans.getOrPut(level.fixture) { samples.first().millis }
                val cached = answeredFromCache(samples, first)
                check(cached.isEmpty()) {
                    "clamd answered ${cached.size} scan(s) of ${level.fixture} from its cache (the first took " +
                            "${seconds(first)} s, then ${seconds(cached.first().millis)} s). Start the measured clamd with " +
                            "`DisableCache yes`, as claude-docs/SCAN-CAPACITY.md describes."
                }
            }
        } finally {
            sampler.interrupt()
        }
    }

    private fun seconds(millis: Long) = "%.1f".format(Locale.ROOT, millis / 1000.0)

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Appends clamd's `STATS` to [file] every ten seconds until interrupted; an unanswered one is recorded as such. */
    private fun sampleStats(host: String, port: Int, file: File) {
        val started = System.nanoTime()
        while (!Thread.currentThread().isInterrupted) {
            val reply = try {
                stats(host, port).replace("\n", " | ")
            } catch (failure: IOException) {
                "no answer: ${failure.message}"
            }
            file.appendText("${TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started)}s\t$reply\n")
            try {
                Thread.sleep(10_000)
            } catch (_: InterruptedException) {
                return
            }
        }
    }

    /** clamd's reply to `zSTATS`, up to its NUL. */
    private fun stats(host: String, port: Int): String = Socket().use { socket ->
        socket.soTimeout = 10_000
        socket.connect(InetSocketAddress(host, port), 10_000)
        socket.getOutputStream().apply {
            write("zSTATS\u0000".toByteArray(Charsets.US_ASCII))
            flush()
        }
        val reply = ByteArrayOutputStream()
        val input = socket.getInputStream()
        while (true) {
            val next = input.read()
            if (next <= 0) break
            reply.write(next)
        }
        reply.toString(Charsets.US_ASCII).trim()
    }
}
