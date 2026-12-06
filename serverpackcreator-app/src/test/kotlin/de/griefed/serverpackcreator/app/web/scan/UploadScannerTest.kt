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

import de.griefed.serverpackcreator.app.web.scan.FakeClamd.Behaviour
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockMultipartFile
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * [UploadScanner] streams an upload to clamd and turns every answer, and every failure to get one, into an outcome;
 * it never throws, and a scan that finds every slot taken gives up quickly rather than queueing behind them.
 */
class UploadScannerTest {
    private val clamd = FakeClamd()

    @AfterEach
    fun stop() {
        clamd.close()
    }

    private fun scanner(
        enabled: Boolean = true,
        maxConcurrent: Int = 10,
        slotWait: Duration = Duration.ofSeconds(5),
        timeout: Duration = Duration.ofSeconds(5),
        port: Int = clamd.port
    ) = UploadScanner(enabled, ClamdClient("127.0.0.1", port, timeout), maxConcurrent, slotWait)

    private fun upload() = MockMultipartFile("file", "pack.zip", "application/zip", ByteArray(4096))

    // Vacuous against a stub that reports everything clean; it pins that a disabled scanner never contacts clamd.
    @Test
    fun aDisabledScannerReportsCleanWithoutAskingClamd() {
        assertEquals(ScanOutcome.Clean, scanner(enabled = false).scan(upload()))
        assertEquals(0, clamd.connections.get())
    }

    @Test
    fun clamdsAnswersBecomeOutcomes() {
        val cases = listOf(
            Behaviour.Reply("stream: OK") to ScanOutcome.Clean,
            Behaviour.Reply("stream: Win.Test.EICAR_HDB-1 FOUND") to ScanOutcome.Threat("Win.Test.EICAR_HDB-1"),
            Behaviour.Reply("stream: Heuristics.Encrypted.Zip FOUND") to
                    ScanOutcome.NotScannable("Heuristics.Encrypted.Zip")
        )
        for ((behaviour, expected) in cases) {
            clamd.behaviour = behaviour
            assertEquals(expected, scanner().scan(upload()), "for $behaviour")
        }
        clamd.behaviour = Behaviour.SizeLimit(maxBytes = 1000)
        assertInstanceOf(ScanOutcome.NotScannable::class.java, scanner().scan(upload()))
        assertEquals(4, clamd.connections.get(), "a case never reached clamd")
    }

    @Test
    fun aClamdThatCannotBeReachedIsUnavailable() {
        assertInstanceOf(ScanOutcome.Unavailable::class.java, scanner(port = FakeClamd.refusingPort()).scan(upload()))
    }

    @Test
    fun aClamdTooSlowForTheTimeoutIsUnavailable() {
        clamd.behaviour = Behaviour.Reply("stream: OK", delay = Duration.ofSeconds(3))

        assertInstanceOf(
            ScanOutcome.Unavailable::class.java, scanner(timeout = Duration.ofSeconds(1)).scan(upload())
        )
    }

    @Test
    fun aScanThatFindsEverySlotTakenIsUnavailableWithoutWaitingLong() {
        clamd.behaviour = Behaviour.Reply("stream: OK", delay = Duration.ofSeconds(3))
        val scanner = scanner(maxConcurrent = 1, slotWait = Duration.ofMillis(200))
        val first = thread { scanner.scan(upload()) }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (clamd.connections.get() < 1 && System.nanoTime() < deadline) {
            Thread.onSpinWait()
        }
        assertEquals(1, clamd.connections.get(), "the first scan never reached clamd")

        val started = System.nanoTime()
        val second = scanner.scan(upload())
        val waited = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)

        assertInstanceOf(ScanOutcome.Unavailable::class.java, second)
        assertTrue(waited < 2_000, "the second scan waited $waited ms for a slot")
        assertEquals(1, clamd.connections.get(), "the second scan reached clamd although no slot was free")
        first.join()
    }
}
