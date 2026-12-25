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
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * What clamd's replies mean: a signature is a threat, a `Heuristics.*` name or a size limit means it could not scan in
 * full, and anything else is no usable answer, so a broken scanner is never reported as a malicious file. A reply cut
 * off before its NUL means what its text means.
 */
class ScanOutcomeTest {

    private fun complete(text: String) = ClamdReply(text, complete = true)

    @Test
    fun aCleanStreamIsClean() {
        assertEquals(ScanOutcome.Clean, ScanOutcome.of(complete("stream: OK")))
    }

    @Test
    fun aSignatureIsAThreatNamedBySignature() {
        assertEquals(ScanOutcome.Threat("Win.Test.EICAR_HDB-1"), ScanOutcome.of(complete("stream: Win.Test.EICAR_HDB-1 FOUND")))
        assertEquals(ScanOutcome.Threat("Eicar-Signature"), ScanOutcome.of(complete("stream: Eicar-Signature FOUND")))
        assertEquals(ScanOutcome.Threat("Java.Malware.Agent-123"), ScanOutcome.of(complete("stream: Java.Malware.Agent-123 FOUND")))
    }

    @Test
    fun aHeuristicMatchOrALimitIsNotScannableNotAThreat() {
        for (reply in listOf(
            "stream: Heuristics.Limits.Exceeded.MaxFileSize FOUND",
            "stream: Heuristics.Limits.Exceeded.MaxScanTime FOUND",
            "stream: Heuristics.Encrypted.Zip FOUND",
            "stream: Heuristics.Broken.Executable FOUND",
            "INSTREAM size limit exceeded. ERROR"
        )) {
            assertInstanceOf(ScanOutcome.NotScannable::class.java, ScanOutcome.of(complete(reply)), reply)
        }
    }

    @Test
    fun anyOtherReplyIsNoUsableAnswer() {
        for (reply in listOf("", "PONG", "Can't allocate memory ERROR", "stream: Can't allocate memory ERROR", "garbage")) {
            assertInstanceOf(ScanOutcome.Unavailable::class.java, ScanOutcome.of(complete(reply)), "'$reply'")
        }
    }

    /** A cut-off reply holding a whole verdict decides as it would complete: the verdict is all there is to it. */
    @Test
    fun aCutOffReplyHoldingAWholeVerdictDecidesAsItWouldComplete() {
        assertEquals(ScanOutcome.Clean, ScanOutcome.of(ClamdReply("stream: OK", complete = false)))
        assertEquals(
            ScanOutcome.Threat("Win.Test.EICAR_HDB-1"),
            ScanOutcome.of(ClamdReply("stream: Win.Test.EICAR_HDB-1 FOUND", complete = false))
        )
        assertEquals(
            ScanOutcome.NotScannable("INSTREAM size limit exceeded. ERROR"),
            ScanOutcome.of(ClamdReply("INSTREAM size limit exceeded. ERROR", complete = false))
        )
    }

    /**
     * A cut-off reply that had begun a verdict about the stream, or got no further than its start, and holds no whole one,
     * is an incomplete verdict: it may have been naming a threat. A cut-off reply that is no verdict about the stream, or
     * holds a whole error line, is no usable answer. Both are named by their length, never by their bytes.
     */
    @Test
    fun aVerdictCutOffBeforeItsEndIsIncompleteAndAnyOtherCutOffReplyIsNoAnswer() {
        for (cut in listOf("stream: Win.Test.EICAR_HDB-1 FOU", "stream: Win", "stream: O", "stream: ", "stream:", "stream", "stre", "s")) {
            assertEquals(
                ScanOutcome.IncompleteVerdict("a verdict cut off after ${cut.length} bytes, before its end"),
                ScanOutcome.of(ClamdReply(cut, complete = false)),
                "'$cut'"
            )
        }
        for (cut in listOf("stream: Can't allocate memory ERROR", "", "S", "HTTP/1.1 400 Bad Request", "PONG")) {
            assertEquals(
                ScanOutcome.Unavailable("a reply cut off after ${cut.length} bytes, before its NUL"),
                ScanOutcome.of(ClamdReply(cut, complete = false)),
                "'$cut'"
            )
        }
    }

    /**
     * clamd refuses a stream past its size limit with one fixed answer, and a reset can cut it off. Cut off after at least
     * "INSTREAM size", it can only be that answer, and the upload could not be scanned in full; anything shorter says too
     * little to be read as anything but no answer.
     */
    @Test
    fun aSizeLimitAnswerCutOffIsStillNotScannable() {
        for (cut in listOf("INSTREAM size limit exc", "INSTREAM size", "INSTREAM size limit exceeded. ERR")) {
            assertEquals(
                ScanOutcome.NotScannable("INSTREAM size limit exceeded, cut off after ${cut.length} bytes"),
                ScanOutcome.of(ClamdReply(cut, complete = false)),
                "'$cut'"
            )
        }
        for (cut in listOf("INSTREAM", "INSTREAM siz", "INSTREAM sizes")) {
            assertEquals(
                ScanOutcome.Unavailable("a reply cut off after ${cut.length} bytes, before its NUL"),
                ScanOutcome.of(ClamdReply(cut, complete = false)),
                "'$cut'"
            )
        }
    }

    /**
     * A complete unexpected reply is clamd's own words: printable, it keeps them, followed by its length, whether it is no
     * usable answer or a verdict in no known shape.
     */
    @Test
    fun aCompleteUnexpectedReplyKeepsItsWordsAndItsLength() {
        assertEquals(
            ScanOutcome.Unavailable("unexpected reply: 'stream: Can't allocate memory ERROR' (35 bytes)"),
            ScanOutcome.of(complete("stream: Can't allocate memory ERROR"))
        )
        assertEquals(
            ScanOutcome.UnrecognisedVerdict("a verdict in no known shape: 'stream: Win.Test.EICAR_HDB-1 FOU' (32 bytes)"),
            ScanOutcome.of(complete("stream: Win.Test.EICAR_HDB-1 FOU"))
        )
    }

    /**
     * A whole reply that began a verdict about the stream, and is neither the clean verdict, a `FOUND` line nor an `ERROR`
     * line, was changed on its way and may name a threat: clamd ends a reply with a NUL, and adds no newline or space.
     */
    @Test
    fun aCompleteVerdictInNoKnownShapeIsUnrecognised() {
        for (reply in listOf(
            "stream: Win.Test.EICAR_HDB-1 FOUND\n",
            "stream:  Win.Test.EICAR_HDB-1 FOUND",
            "stream: Win.Test.EICAR_HDB-1 FOUND ",
            "stream: OK\n",
            "stream: FOUND",
            "stream: ",
            "stream:"
        )) {
            assertInstanceOf(ScanOutcome.UnrecognisedVerdict::class.java, ScanOutcome.of(complete(reply)), "'$reply'")
        }
        assertEquals(
            ScanOutcome.UnrecognisedVerdict("a verdict in no known shape: 'stream: Win.Test.EICAR_HDB-1 FOUND\\n' (35 bytes)"),
            ScanOutcome.of(complete("stream: Win.Test.EICAR_HDB-1 FOUND\n"))
        )
        assertEquals(ScanOutcome.Clean, ScanOutcome.of(complete("stream: OK")))
    }

    /**
     * clamd's error line names the failure, never a signature, so a reply ending in ` ERROR` that also says ` FOUND` is a
     * verdict changed on its way: whole it is unrecognised, cut off incomplete. A plain error line stays no answer.
     */
    @Test
    fun aVerdictEndingLikeAnErrorLineIsStillAVerdict() {
        val mangled = "stream: Win.Test.EICAR_HDB-1 FOUND ERROR"

        assertInstanceOf(ScanOutcome.UnrecognisedVerdict::class.java, ScanOutcome.of(complete(mangled)))
        assertEquals(
            ScanOutcome.IncompleteVerdict("a verdict cut off after ${mangled.length} bytes, before its end"),
            ScanOutcome.of(ClamdReply(mangled, complete = false))
        )
        assertInstanceOf(ScanOutcome.Unavailable::class.java, ScanOutcome.of(complete("stream: Can't allocate memory ERROR")))
    }

    /** Whatever could end a log line, drive a terminal or read ambiguously is escaped, so one reply is one line. */
    @Test
    fun anUnexpectedReplyIsEscapedForTheLog() {
        val forged = "ERR\r\n2026-12-14 INFO forged\u001b[2J\tend\\\u007f\ufffd"

        val reason = (ScanOutcome.of(complete(forged)) as ScanOutcome.Unavailable).reason

        assertEquals("unexpected reply: 'ERR\\r\\n2026-12-14 INFO forged\\u001b[2J\\tend\\\\\\u007f\\ufffd' (38 bytes)", reason)
        assertTrue(reason.none { it.code < 0x20 || it.code > 0x7e }, reason)
    }

    /**
     * A recognised reply is logged too, as a signature or the size limit's words, so it is escaped the same way; clamd's
     * own names and words are printable and come through unchanged.
     */
    @Test
    fun aRecognisedReplyIsEscapedForTheLogToo() {
        assertEquals(
            ScanOutcome.Threat("Evil\\u001b[2JName"),
            ScanOutcome.of(complete("stream: Evil\u001b[2JName FOUND"))
        )
        assertEquals(
            ScanOutcome.NotScannable("Heuristics.Odd\\u001b[0m"),
            ScanOutcome.of(complete("stream: Heuristics.Odd\u001b[0m FOUND"))
        )
        val forgedLimit = (ScanOutcome.of(complete("INSTREAM size limit exceeded.\r\n2026 forged ERROR")) as ScanOutcome.NotScannable).reason
        assertEquals("INSTREAM size limit exceeded.\\r\\n2026 forged ERROR", forgedLimit)
        assertEquals(ScanOutcome.Threat("Win.Test.EICAR_HDB-1"), ScanOutcome.of(complete("stream: Win.Test.EICAR_HDB-1 FOUND")))
        assertEquals(
            ScanOutcome.NotScannable("INSTREAM size limit exceeded. ERROR"),
            ScanOutcome.of(complete("INSTREAM size limit exceeded. ERROR"))
        )
    }

    /** A long reply is cut at 256 characters of its escaped text, between two escapes, and still names its whole length. */
    @Test
    fun aLongUnexpectedReplyIsCappedAndNamesItsLength() {
        assertEquals(
            ScanOutcome.Unavailable("unexpected reply: '${"x".repeat(256)}'... (4096 bytes)"),
            ScanOutcome.of(complete("x".repeat(4096)))
        )
        assertEquals(
            ScanOutcome.Unavailable("unexpected reply: '${"\\u001b".repeat(42)}'... (300 bytes)"),
            ScanOutcome.of(complete("\u001b".repeat(300)))
        )
        assertEquals(
            ScanOutcome.Unavailable("unexpected reply: '${"y".repeat(256)}' (256 bytes)"),
            ScanOutcome.of(complete("y".repeat(256)))
        )
    }
}
