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

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import de.griefed.serverpackcreator.app.web.modpack.ZipResponse
import de.griefed.serverpackcreator.app.web.upload.AddressLists
import de.griefed.serverpackcreator.app.web.upload.MutableClock
import de.griefed.serverpackcreator.app.web.upload.UploadBans
import de.griefed.serverpackcreator.app.web.upload.on27th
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
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.http.ResponseEntity
import org.springframework.mock.web.MockMultipartFile
import org.springframework.core.io.InputStreamSource
import java.time.Duration
import java.util.Collections

/**
 * The four outcomes of a scan and what each one means for the upload and its address: a clean upload is stored, a
 * threat is discarded and bans the address for a day (only when bans are on, and the answer says so only then), an
 * upload clamd could not scan in full is refused without a ban, and a scanner that gives no answer refuses the upload,
 * or with fail-open lets it through unscanned. A user is never told the file was malicious unless clamd said so, and
 * never told which signature matched. A threat from a whitelisted address is discarded like any other, without a ban.
 */
class UploadScreeningTest {
    private val clock = MutableClock(on27th("12:00:00"))
    private val banStore = InMemoryBanStore()
    private val upload = MockMultipartFile("file", "pack.zip", "application/zip", ByteArray(16))
    private val client = "203.0.113.7"

    private val logger = LogManager.getLogger(UploadScreening::class.java) as Logger
    private val warnings: MutableList<LogEvent> = Collections.synchronizedList(mutableListOf())
    private val appender = object : AbstractAppender("uploadScreeningTest", null, null, true, Property.EMPTY_ARRAY) {
        override fun append(event: LogEvent) {
            if (event.level == Level.WARN) {
                warnings.add(event.toImmutable())
            }
        }
    }

    @BeforeEach
    fun attach() {
        appender.start()
        logger.addAppender(appender)
    }

    @AfterEach
    fun detach() {
        logger.removeAppender(appender)
        appender.stop()
    }

    private fun screening(
        outcome: ScanOutcome,
        banning: Boolean = true,
        failOpen: Boolean = false,
        addresses: AddressLists = AddressLists.NONE
    ) = UploadScreening({ outcome }, UploadBans(banning, banStore, clock, addresses), failOpen)

    private fun json(answer: ResponseEntity<ZipResponse>): JsonNode =
        ObjectMapper().readTree(ObjectMapper().writeValueAsString(answer.body))

    private fun assertRefusal(answer: ResponseEntity<ZipResponse>?, status: Int, rejection: String): JsonNode {
        val entity = checkNotNull(answer) { "the upload was admitted" }
        assertEquals(status, entity.statusCode.value())
        val body = json(entity)
        assertFalse(body["success"].asBoolean())
        assertEquals("ERROR", body["status"].asText())
        assertEquals(rejection, body["rejection"].asText())
        return body
    }

    // Vacuous against a stub that admits everything; it pins that a clean upload goes on to be stored.
    @Test
    fun aCleanUploadMayBeStored() {
        assertNull(screening(ScanOutcome.Clean).screen(upload, client))
    }

    @Test
    fun aThreatIsDiscardedAndBansItsAddressForADay() {
        val answer = screening(ScanOutcome.Threat("Win.Test.EICAR_HDB-1")).screen(upload, client)

        val body = assertRefusal(answer, 422, "THREAT")
        assertEquals("2027-03-28T12:00:00Z", body["bannedUntil"].asText())
        assertTrue(body["message"].asText().contains("security"), body["message"].asText())
        assertFalse(body.toString().contains("EICAR"), "the answer names the signature: $body")
        assertEquals(mapOf(client to on27th("12:00:00").plusSeconds(86_400)), banStore.bans.toMap())
        val logged = warnings.map { it.message.formattedMessage }
        assertTrue(logged.any { it.contains("Win.Test.EICAR_HDB-1") && it.contains(client) }, "warnings: $logged")
    }

    @Test
    fun aThreatWhileBansAreOffIsDiscardedWithoutABanAndClaimsNone() {
        val answer = screening(ScanOutcome.Threat("Win.Test.EICAR_HDB-1"), banning = false).screen(upload, client)

        val body = assertRefusal(answer, 422, "THREAT")
        assertFalse(body.has("bannedUntil"), "the answer claims a ban that does not exist: $body")
        assertEquals(emptyMap<String, Any>(), banStore.bans.toMap())
    }

    @Test
    fun anUploadClamdCouldNotScanInFullIsRefusedWithoutABan() {
        val answer = screening(ScanOutcome.NotScannable("Heuristics.Limits.Exceeded.MaxFileSize")).screen(upload, client)

        val body = assertRefusal(answer, 422, "NOT_SCANNABLE")
        assertFalse(body.has("bannedUntil"))
        assertEquals(emptyMap<String, Any>(), banStore.bans.toMap())
    }

    @Test
    fun whileClamdGivesNoAnswerTheUploadIsRefusedAndNobodyIsAccused() {
        val answer = screening(ScanOutcome.Unavailable("Connection refused")).screen(upload, client)

        val body = assertRefusal(answer, 503, "SCANNER_UNAVAILABLE")
        assertEquals("60", checkNotNull(answer).headers.getFirst("Retry-After"))
        val message = body["message"].asText().lowercase()
        assertFalse(message.contains("threat") || message.contains("malicious") || message.contains("security"), message)
        assertEquals(emptyMap<String, Any>(), banStore.bans.toMap())
    }

    @Test
    fun failOpenStoresAnUploadUnscannedWhileClamdIsDownAndSaysSo() {
        assertNull(screening(ScanOutcome.Unavailable("Connection refused"), failOpen = true).screen(upload, client))

        val logged = warnings.map { it.message.formattedMessage }
        assertEquals(1, logged.size, "warnings: $logged")
        assertTrue(logged.single().contains("unscanned"), logged.single())
    }

    /** What the screening answers to clamd's [behaviour], end to end, with every message the client and it logged. */
    private fun screenAgainst(
        behaviour: FakeClamd.Behaviour,
        failOpen: Boolean
    ): Pair<ResponseEntity<ZipResponse>?, List<String>> {
        val logged = Collections.synchronizedList(mutableListOf<String>())
        val everything = object : AbstractAppender("screenAgainst", null, null, true, Property.EMPTY_ARRAY) {
            override fun append(event: LogEvent) {
                logged += event.message.formattedMessage
            }
        }
        val loggers = listOf(ClamdClient::class.java, UploadScreening::class.java).map { LogManager.getLogger(it) as Logger }
        everything.start()
        loggers.forEach { it.addAppender(everything) }
        try {
            FakeClamd().use { clamd ->
                clamd.behaviour = behaviour
                val scanner = UploadScanner(true, ClamdClient("127.0.0.1", clamd.port, Duration.ofSeconds(5)), 1, Duration.ofSeconds(5))
                val bans = UploadBans(true, banStore, clock, AddressLists.NONE)
                return UploadScreening(scanner, bans, failOpen).screen(upload, client) to logged.toList()
            }
        } finally {
            loggers.forEach { it.removeAppender(everything) }
            everything.stop()
        }
    }

    /**
     * A verdict clamd began about the stream and could not finish may have been naming a threat, so the upload is refused
     * as when clamd gives no answer, retryable, and fail-open does not store it. No log message carries the reply's bytes.
     */
    @Test
    fun aVerdictCutOffBeforeItsEndIsRefusedWhetherOrNotFailOpenIsOn() {
        val cutOff = "stream: Win.Test.EICAR_HDB-1 FOU"
        for (failOpen in listOf(false, true)) {
            val (answer, logged) = screenAgainst(FakeClamd.Behaviour.ReplyWithoutNul(cutOff), failOpen)

            assertRefusal(answer, 503, "SCANNER_UNAVAILABLE")
            assertEquals("60", checkNotNull(answer).headers.getFirst("Retry-After"), "fail-open $failOpen")
            assertTrue(logged.none { it.contains(cutOff) || it.contains("EICAR") }, "the reply's bytes were logged: $logged")
        }
        assertEquals(emptyMap<String, Any>(), banStore.bans.toMap())
    }

    /** A size-limit answer cut off by a reset still refuses the upload as not scannable: fail-open never stores it. */
    @Test
    fun aSizeLimitAnswerCutOffIsRefusedAsNotScannableWhetherOrNotFailOpenIsOn() {
        for (failOpen in listOf(false, true)) {
            val (answer, _) = screenAgainst(FakeClamd.Behaviour.ReplyWithoutNul("INSTREAM size limit exc"), failOpen)
            assertRefusal(answer, 422, "NOT_SCANNABLE")
        }
        assertEquals(emptyMap<String, Any>(), banStore.bans.toMap())
    }

    /** A cut-off reply that got no further than the start of `stream:` may have been a verdict too. */
    @Test
    fun aCutOffStartOfAVerdictIsRefusedWhetherOrNotFailOpenIsOn() {
        for (failOpen in listOf(false, true)) {
            val (answer, logged) = screenAgainst(FakeClamd.Behaviour.ReplyWithoutNul("stre"), failOpen)

            assertRefusal(answer, 503, "SCANNER_UNAVAILABLE")
            assertTrue(logged.none { it.contains("'stre") }, "the reply's bytes were logged: $logged")
        }
    }

    /**
     * A whole verdict in no shape clamd answers in may name a threat, so it is refused as when clamd gives no answer, and
     * fail-open does not store it. Its words reach the log escaped, as clamd's own words do.
     */
    @Test
    fun aVerdictInNoKnownShapeIsRefusedWhetherOrNotFailOpenIsOn() {
        for (odd in listOf(
            "stream: Win.Test.EICAR_HDB-1 FOUND\n",
            "stream:  Win.Test.EICAR_HDB-1 FOUND",
            "stream: Win.Test.EICAR_HDB-1 FOUND ",
            "stream: Win.Test.EICAR_HDB-1 FOUND ERROR"
        )) {
            for (failOpen in listOf(false, true)) {
                val (answer, logged) = screenAgainst(FakeClamd.Behaviour.Reply(odd), failOpen)

                assertRefusal(answer, 503, "SCANNER_UNAVAILABLE")
                assertTrue(logged.none { line -> line.any { it == '\r' || it == '\n' } }, "a raw line break was logged: $logged")
            }
        }
        assertEquals(emptyMap<String, Any>(), banStore.bans.toMap())
    }

    /** A cut-off reply that is no verdict about the stream is clamd giving no answer, and follows the fail-open setting. */
    @Test
    fun aCutOffReplyThatIsNoVerdictFollowsTheFailOpenSetting() {
        val noVerdict = FakeClamd.Behaviour.ReplyWithoutNul("HTTP/1.1 400 Bad Request")

        assertRefusal(screenAgainst(noVerdict, failOpen = false).first, 503, "SCANNER_UNAVAILABLE")
        assertNull(screenAgainst(noVerdict, failOpen = true).first, "fail-open stores an upload clamd gave no answer for")
    }

    /** The clean verdict is all there is to it, so a cut-off `stream: OK` stores the upload as a complete one does. */
    @Test
    fun aCutOffCleanVerdictIsClean() {
        for (failOpen in listOf(false, true)) {
            assertNull(screenAgainst(FakeClamd.Behaviour.ReplyWithoutNul("stream: OK"), failOpen).first, "fail-open $failOpen")
        }
    }

    /** An unexpected reply reaches the log escaped, so whatever answered on clamd's port cannot forge a log line. */
    @Test
    fun anUnexpectedReplyCannotForgeALogLine() {
        val forged = "stream: x\r\n2026-12-14 INFO forged\u001b[2J ERROR"

        val (answer, logged) = screenAgainst(FakeClamd.Behaviour.Reply(forged), failOpen = false)

        assertRefusal(answer, 503, "SCANNER_UNAVAILABLE")
        val warning = logged.single { it.startsWith("ClamAV gave no answer") }
        assertTrue(warning.none { it == '\r' || it == '\n' || it == '\u001b' }, "a raw control character was logged: $warning")
        assertTrue(warning.contains("x\\r\\n2026-12-14 INFO forged\\u001b[2J ERROR' (43 bytes)"), warning)
    }

    /** A recognised reply reaches the log escaped as well: neither a signature nor the size limit's words can forge a line. */
    @Test
    fun aRecognisedReplyCannotForgeALogLine() {
        val threat = screenAgainst(FakeClamd.Behaviour.Reply("stream: Evil\u001b[2JName FOUND"), failOpen = false)
        assertRefusal(threat.first, 422, "THREAT")
        val limit = screenAgainst(FakeClamd.Behaviour.Reply("INSTREAM size limit exceeded.\r\n2026 forged ERROR"), failOpen = false)
        assertRefusal(limit.first, 422, "NOT_SCANNABLE")

        val logged = threat.second + limit.second
        assertTrue(logged.none { line -> line.any { it == '\r' || it == '\n' || it == '\u001b' } }, "a raw control character was logged: $logged")
        assertTrue(logged.any { it.contains("Evil\\u001b[2JName") }, "logged: $logged")
        assertTrue(logged.any { it.contains("exceeded.\\r\\n2026 forged ERROR") }, "logged: $logged")
    }

    /** Complete verdicts end to end: a clean one stores the upload, a signature discards it and bans its address. */
    @Test
    fun completeVerdictsDecideAsTheyAlwaysHave() {
        for (failOpen in listOf(false, true)) {
            assertNull(screenAgainst(FakeClamd.Behaviour.Reply("stream: OK"), failOpen).first, "fail-open $failOpen")
            val threat = screenAgainst(FakeClamd.Behaviour.Reply("stream: Win.Test.EICAR_HDB-1 FOUND"), failOpen).first
            assertRefusal(threat, 422, "THREAT")
        }
        assertEquals(1, banStore.bans.size)
    }

    @Test
    fun failOpenCoversOnlyAMissingAnswerNeverAThreatOrAnUnscannableUpload() {
        assertRefusal(screening(ScanOutcome.Threat("Java.Malware.Agent-1"), failOpen = true).screen(upload, client), 422, "THREAT")
        assertRefusal(screening(ScanOutcome.NotScannable("Heuristics.Encrypted.Zip"), failOpen = true).screen(upload, client), 422, "NOT_SCANNABLE")
    }

    @Test
    fun aThreatFromAnIpv6AddressBansTheSlash64ItsUploadsCountAgainst() {
        screening(ScanOutcome.Threat("Win.Test.EICAR_HDB-1")).screen(upload, "2001:db8:1:2::9")

        assertEquals(setOf("2001:db8:1:2::/64"), banStore.bans.keys)
    }

    @Test
    fun aThreatFromAWhitelistedAddressIsDiscardedWithoutABanAndTheLogSaysWhy() {
        val whitelisted = AddressLists.of(listOf("203.0.113.0/24"), emptyList())

        val answer = screening(ScanOutcome.Threat("Win.Test.EICAR_HDB-1"), addresses = whitelisted).screen(upload, client)

        val body = assertRefusal(answer, 422, "THREAT")
        assertFalse(body.has("bannedUntil"), "the answer claims a ban that does not exist: $body")
        assertEquals(emptyMap<String, Any>(), banStore.bans.toMap())
        val logged = warnings.map { it.message.formattedMessage }
        assertTrue(logged.any { it.contains("Win.Test.EICAR_HDB-1") && it.contains("whitelist") }, "warnings: $logged")
    }

    /** The screening asks the scanner about its capacity only when clamd actually answered the scan. */
    @Test
    fun theScreeningChecksCapacityOnlyAfterClamdAnswered() {
        val scanner = object : FileScanner {
            var outcome: ScanOutcome = ScanOutcome.Clean
            var checks = 0
            override fun scan(upload: InputStreamSource) = outcome
            override fun checkCapacity() {
                checks++
            }
        }
        val screening = UploadScreening(scanner, UploadBans(true, banStore, clock, AddressLists.NONE), false)

        screening.screen(upload, client)
        assertEquals(1, scanner.checks)

        scanner.outcome = ScanOutcome.Unavailable("down")
        screening.screen(upload, client)
        assertEquals(1, scanner.checks, "an unanswered scan was checked for capacity")
    }
}
