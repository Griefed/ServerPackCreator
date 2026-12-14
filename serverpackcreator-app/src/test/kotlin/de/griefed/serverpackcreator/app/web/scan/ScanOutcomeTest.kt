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
        for (reply in listOf("", "PONG", "Can't allocate memory ERROR", "stream: ", "stream: FOUND", "garbage")) {
            assertInstanceOf(ScanOutcome.Unavailable::class.java, ScanOutcome.of(complete(reply)), "'$reply'")
        }
    }

    /**
     * A recognised answer decides as it would complete, and anything else is no usable answer named by its length alone,
     * never by its bytes. A complete unexpected reply is clamd's own words and keeps them.
     */
    @Test
    fun aReplyCutOffBeforeItsNulIsReadByItsTextAndNamedByItsLengthAlone() {
        assertEquals(ScanOutcome.Clean, ScanOutcome.of(ClamdReply("stream: OK", complete = false)))
        assertEquals(
            ScanOutcome.Threat("Win.Test.EICAR_HDB-1"),
            ScanOutcome.of(ClamdReply("stream: Win.Test.EICAR_HDB-1 FOUND", complete = false))
        )
        assertEquals(
            ScanOutcome.NotScannable("INSTREAM size limit exceeded. ERROR"),
            ScanOutcome.of(ClamdReply("INSTREAM size limit exceeded. ERROR", complete = false))
        )
        assertEquals(
            ScanOutcome.Unavailable("a reply cut off after 32 bytes, before its NUL"),
            ScanOutcome.of(ClamdReply("stream: Win.Test.EICAR_HDB-1 FOU", complete = false))
        )
        assertEquals(
            ScanOutcome.Unavailable("unexpected reply: 'stream: Win.Test.EICAR_HDB-1 FOU'"),
            ScanOutcome.of(complete("stream: Win.Test.EICAR_HDB-1 FOU"))
        )
    }
}
