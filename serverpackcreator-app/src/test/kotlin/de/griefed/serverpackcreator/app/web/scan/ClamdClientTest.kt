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

import de.griefed.serverpackcreator.app.web.scan.ClamdClient.Companion.CHUNK_BYTES
import de.griefed.serverpackcreator.app.web.scan.FakeClamd.Behaviour
import org.apache.logging.log4j.Level
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.core.LogEvent
import org.apache.logging.log4j.core.Logger
import org.apache.logging.log4j.core.appender.AbstractAppender
import org.apache.logging.log4j.core.config.Property
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.assertThrows
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.time.Duration
import java.util.Collections
import java.util.concurrent.TimeUnit

/**
 * [ClamdClient] against a fake clamd: the `INSTREAM` framing and its terminator, a stream sent while it is read rather
 * than held whole, the reply, clamd's own refusal of a stream over its limit, and every way the exchange can fail
 * within the timeout instead of hanging.
 */
class ClamdClientTest {
    private val clamd = FakeClamd()

    @AfterEach
    fun stop() {
        clamd.close()
    }

    private fun client(timeout: Duration = Duration.ofSeconds(5), port: Int = clamd.port) =
        ClamdClient("127.0.0.1", port, timeout)

    private fun zeros(size: Int): InputStream = ByteArrayInputStream(ByteArray(size))

    private fun elapsedMillis(block: () -> Unit): Long {
        val started = System.nanoTime()
        block()
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
    }

    @Test
    fun theStreamIsSentInLengthPrefixedChunksAndTerminated() {
        val size = CHUNK_BYTES * 2 + 1000

        val reply = client().scan(zeros(size))

        assertEquals("stream: OK", reply.text)
        assertEquals(listOf("zINSTREAM"), clamd.commands)
        assertEquals(size.toLong(), clamd.received.get())
        assertTrue(clamd.chunkSizes.all { it in 1..CHUNK_BYTES }, "chunk sizes: ${clamd.chunkSizes}")
        assertTrue(clamd.terminated, "the stream was not ended with a zero length")
    }

    @Test
    fun anEmptyStreamIsOnlyTheTerminator() {
        assertEquals("stream: OK", client().scan(zeros(0)).text)

        assertEquals(emptyList<Int>(), clamd.chunkSizes)
        assertTrue(clamd.terminated)
    }

    @Test
    fun theReplyComesBackWithoutItsNul() {
        clamd.behaviour = Behaviour.Reply("stream: Win.Test.EICAR_HDB-1 FOUND")

        assertEquals("stream: Win.Test.EICAR_HDB-1 FOUND", client().scan(zeros(10)).text)
    }

    /**
     * The stream is sent while it is read, in bounded memory: the input withholds its last chunk until clamd has the
     * first, which a client reading everything before sending anything would never get to.
     */
    @Test
    fun aLargeStreamIsSentWhileItIsReadNeverHeldWhole() {
        val input = object : InputStream() {
            val size = CHUNK_BYTES * 3L
            var served = 0L
            var largestRead = 0

            override fun read(): Int = throw UnsupportedOperationException("read in chunks")

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                largestRead = maxOf(largestRead, length)
                if (served >= size) {
                    return -1
                }
                if (served >= CHUNK_BYTES * 2 && !clamd.firstChunk.await(5, TimeUnit.SECONDS)) {
                    throw IOException("clamd had nothing yet: the client was holding the stream instead of sending it")
                }
                val count = minOf(length.toLong(), size - served).toInt()
                served += count
                return count
            }
        }

        assertEquals("stream: OK", client().scan(input).text)
        assertTrue(input.largestRead <= CHUNK_BYTES, "the client asked for ${input.largestRead} bytes at once")
        assertEquals(input.size, clamd.received.get())
    }

    @Test
    fun aStreamOverClamdsLimitGetsClamdsAnswerRatherThanAnError() {
        clamd.behaviour = Behaviour.SizeLimit(maxBytes = CHUNK_BYTES * 4L)

        assertEquals("INSTREAM size limit exceeded. ERROR", client().scan(zeros(CHUNK_BYTES * 64)).text)
    }

    @Test
    @Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    fun aReplyLaterThanTheTimeoutEndsTheScanWithAnError() {
        clamd.behaviour = Behaviour.Reply("stream: OK", delay = Duration.ofSeconds(5))

        val elapsed = elapsedMillis { assertThrows<IOException> { client(timeout = Duration.ofSeconds(1)).scan(zeros(100)) } }

        assertTrue(elapsed < 4_000, "the scan waited $elapsed ms on a one-second timeout")
    }

    @Test
    @Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    fun aClamdThatStopsReadingCannotHoldTheScanPastTheTimeout() {
        clamd.behaviour = Behaviour.StopReading

        val elapsed = elapsedMillis {
            assertThrows<IOException> { client(timeout = Duration.ofSeconds(1)).scan(zeros(64 * 1024 * 1024)) }
        }

        assertTrue(elapsed < 5_000, "a write clamd never read held the scan for $elapsed ms on a one-second timeout")
    }

    @Test
    fun aConnectionClosedWithoutAReplyIsAnError() {
        clamd.behaviour = Behaviour.CloseWithoutReply

        assertThrows<IOException> { client().scan(zeros(CHUNK_BYTES)) }
    }

    /** clamd closing right after its text, the NUL never sent, leaves the text it did send as the reply, incomplete. */
    @Test
    fun aReplyCutOffBeforeItsNulIsTheTextThatArrived() {
        clamd.behaviour = Behaviour.ReplyWithoutNul("stream: Win.Test.EICAR_HDB-1 FOU")

        assertEquals(ClamdReply("stream: Win.Test.EICAR_HDB-1 FOU", complete = false), client().scan(zeros(10)))
    }

    /**
     * A reply cut off before its NUL is logged once, as a warning naming the exchange, clamd's address and how many bytes
     * arrived, and never the bytes themselves: they are whatever answered on that port. The reply it returns is the one
     * it returned without the warning, so the scan's outcome does not change.
     */
    @Test
    fun aReplyCutOffBeforeItsNulIsReportedWithoutItsContent() {
        val cutOff = "stream: Win.Test.EICAR_HDB-1 FOU"
        clamd.behaviour = Behaviour.ReplyWithoutNul(cutOff)

        val warnings = warningsDuring { assertEquals(ClamdReply(cutOff, complete = false), client().scan(zeros(10))) }

        assertEquals(1, warnings.size, "warnings: $warnings")
        val warning = warnings.single()
        assertTrue(
            warning.contains("127.0.0.1:${clamd.port}") && warning.contains("${cutOff.length} bytes") && warning.contains("NUL"),
            warning
        )
        assertTrue(!warning.contains("EICAR") && !warning.contains("FOU"), "the reply's bytes were logged: $warning")
    }

    /** A complete reply, NUL and all, is not reported. */
    @Test
    fun aCompleteReplyIsNotReported() {
        clamd.behaviour = Behaviour.Reply("stream: OK")

        val warnings = warningsDuring { assertEquals(ClamdReply("stream: OK", complete = true), client().scan(zeros(10))) }

        assertEquals(emptyList<String>(), warnings)
    }

    /** The WARN and ERROR messages [ClamdClient] logs while [block] runs. */
    private fun warningsDuring(block: () -> Unit): List<String> {
        val logger = LogManager.getLogger(ClamdClient::class.java) as Logger
        val messages = Collections.synchronizedList(mutableListOf<String>())
        val appender = object : AbstractAppender("clamdClientTest", null, null, true, Property.EMPTY_ARRAY) {
            override fun append(event: LogEvent) {
                if (event.level.isMoreSpecificThan(Level.WARN)) {
                    messages += event.message.formattedMessage
                }
            }
        }
        appender.start()
        logger.addAppender(appender)
        try {
            block()
        } finally {
            logger.removeAppender(appender)
            appender.stop()
        }
        return messages.toList()
    }

    /**
     * The reply is bounded at 4096 bytes before its NUL: that many are read, one more is an error. The error names none of
     * the bytes, which are whatever answered on clamd's port.
     */
    @Test
    fun aReplyLongerThanTheCapIsAnErrorWithOrWithoutItsNul() {
        val atTheCap = "x".repeat(4096)
        clamd.behaviour = Behaviour.Reply(atTheCap)
        assertEquals(atTheCap, client().scan(zeros(10)).text)

        val tooLong = mapOf(
            "with its NUL" to Behaviour.Reply("y".repeat(4097)),
            "without its NUL" to Behaviour.ReplyWithoutNul("y".repeat(4097))
        )
        for ((description, behaviour) in tooLong) {
            clamd.behaviour = behaviour
            val failure = assertThrows<IOException>("a 4097-byte reply $description") { client().scan(zeros(10)) }
            assertFalse(failure.message.orEmpty().contains("yyyy"), "the error carries the reply: ${failure.message}")
        }
    }

    /** A reply arrives in as many reads as the network makes of it, the NUL possibly alone in the last. */
    @Test
    @Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    fun aReplySplitAcrossSeveralReadsIsJoined() {
        clamd.behaviour = Behaviour.SplitReply(listOf("stream: Win.", "Test.EICAR", "_HDB-1 FOUND"))

        assertEquals("stream: Win.Test.EICAR_HDB-1 FOUND", client().scan(zeros(10)).text)
    }

    @Test
    fun aRefusedConnectionIsAnError() {
        assertThrows<ConnectException> { client(port = FakeClamd.refusingPort()).scan(zeros(10)) }
    }

    /** `STATS` asks clamd and the answer names the maximum on its THREADS line. */
    @Test
    fun statsAsksClamdAndNamesItsMaximumThreads() {
        clamd.stats = STATS_REPLY

        val reply = client().stats()

        assertEquals(listOf("zSTATS"), clamd.commands)
        assertEquals(10, ClamdClient.maxThreadsIn(reply.text))
    }

    /** A reply without a THREADS line names no maximum. */
    @Test
    fun aReportWithoutAThreadsLineNamesNoMaximum() {
        assertNull(ClamdClient.maxThreadsIn("UNKNOWN COMMAND"))
    }

    /** A clamd that never answers STATS holds it for the stats deadline, not the scan's whole timeout. */
    @Test
    @Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    fun aStatsExchangeEndsAtItsOwnDeadlineNotTheScansTimeout() {
        clamd.statsHang = true
        val client = ClamdClient("127.0.0.1", clamd.port, Duration.ofSeconds(20), Duration.ofMillis(300))
        val started = System.nanoTime()
        assertThrows<IOException> { client.stats() }
        val elapsed = Duration.ofNanos(System.nanoTime() - started)
        assertTrue(
            elapsed < Duration.ofSeconds(5),
            "a STATS exchange that is answered once, on the path that answers an upload, ran for $elapsed - " +
                "the scan's 20 s timeout, not its own"
        )
    }

    private companion object {
        /** What a real clamd answers `STATS` with, truncated to the lines that matter. */
        const val STATS_REPLY =
            "POOLS: 1\n\nSTATE: VALID PRIMARY\nTHREADS: live 1  idle 0 max 10 idle-timeout 30\nQUEUE: 0 items\n" +
                    "\tSTATS 0.000024 \n\nMEMSTATS: heap N/A mmap N/A used N/A free N/A releasable N/A pools 1 " +
                    "pools_used 964.023M pools_total 964.051M\nEND"
    }
}
