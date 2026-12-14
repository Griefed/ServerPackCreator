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

    /**
     * A clamd reply cut off before its NUL decides the upload as it always did, refused or with fail-open stored, and no
     * log message carries its bytes, which are whatever answered on clamd's port: the screening's warnings name the cut
     * and its length instead.
     */
    @Test
    fun aReplyCutOffBeforeItsNulDecidesAsBeforeAndIsLoggedWithoutItsBytes() {
        val cutOff = "stream: Win.Test.EICAR_HDB-1 FOU"
        val logged = Collections.synchronizedList(mutableListOf<String>())
        val everything = object : AbstractAppender("cutOffReplyTest", null, null, true, Property.EMPTY_ARRAY) {
            override fun append(event: LogEvent) {
                logged += event.message.formattedMessage
            }
        }
        val loggers = listOf(ClamdClient::class.java, UploadScreening::class.java).map { LogManager.getLogger(it) as Logger }
        everything.start()
        loggers.forEach { it.addAppender(everything) }
        try {
            FakeClamd().use { clamd ->
                clamd.behaviour = FakeClamd.Behaviour.ReplyWithoutNul(cutOff)
                val client = ClamdClient("127.0.0.1", clamd.port, Duration.ofSeconds(5))
                val scanner = UploadScanner(true, client, 1, Duration.ofSeconds(5))
                val bans = UploadBans(true, banStore, clock, AddressLists.NONE)

                assertRefusal(UploadScreening(scanner, bans, false).screen(upload, this.client), 503, "SCANNER_UNAVAILABLE")
                assertNull(UploadScreening(scanner, bans, true).screen(upload, this.client), "fail-open did not store it")
            }
        } finally {
            loggers.forEach { it.removeAppender(everything) }
            everything.stop()
        }

        assertTrue(logged.none { it.contains(cutOff) || it.contains("EICAR") }, "the reply's bytes were logged: $logged")
        val screeningWarnings = logged.filter { it.startsWith("ClamAV gave no answer") }
        assertEquals(2, screeningWarnings.size, "logged: $logged")
        assertTrue(screeningWarnings.all { it.contains("${cutOff.length} bytes") }, "screening warnings: $screeningWarnings")
        assertEquals(emptyMap<String, Any>(), banStore.bans.toMap())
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
}
