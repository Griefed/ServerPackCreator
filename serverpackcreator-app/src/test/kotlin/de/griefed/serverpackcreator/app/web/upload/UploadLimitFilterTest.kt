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
package de.griefed.serverpackcreator.app.web.upload

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import de.griefed.serverpackcreator.app.web.RecordingChain
import de.griefed.serverpackcreator.app.web.UntouchableRequest
import de.griefed.serverpackcreator.app.web.scan.InMemoryBanStore
import jakarta.servlet.http.HttpServletRequest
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
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import java.util.Collections

/**
 * [UploadLimitFilter] refuses an upload from a blacklisted address, then one from a banned address, then one over the
 * limit counted by the container's remote address, before anything reads its body, writing the refusal itself; every
 * other request, and every admitted upload, passes through unwrapped.
 *
 * "Before the body is read" is checked as [de.griefed.serverpackcreator.app.web.maintenance.MaintenanceFilterTest]
 * checks it: the request fails the test on any body or parameter read, and the chain records whether the servlet, where
 * the multipart body is parsed, was reached.
 */
class UploadLimitFilterTest {
    private val clock = MutableClock(on27th("11:55:00"))
    private val store = InMemoryAdmissionStore()
    private val banStore = InMemoryBanStore()
    private val mapper = ObjectMapper()

    private val logger = LogManager.getLogger(UploadLimitFilter::class.java) as Logger
    private val warnings: MutableList<LogEvent> = Collections.synchronizedList(mutableListOf())
    private val appender = object : AbstractAppender("uploadLimitFilterTest", null, null, true, Property.EMPTY_ARRAY) {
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

    private fun filter(
        enabled: Boolean = true,
        limit: Int = 1,
        forwardedHeadersHandled: Boolean = true,
        admissions: UploadAdmissionStore = store,
        banning: Boolean = true,
        addresses: AddressLists = AddressLists.NONE
    ) = UploadLimitFilter(
        UploadLimiter(enabled, limit, admissions, clock),
        UploadBans(banning, banStore, clock, addresses),
        forwardedHeadersHandled,
        mapper
    )

    private fun request(
        method: String,
        uri: String,
        remoteAddress: String = "203.0.113.7",
        configure: (MockHttpServletRequest) -> Unit = {}
    ): HttpServletRequest =
        UntouchableRequest(MockHttpServletRequest(method, uri).also {
            it.remoteAddr = remoteAddress
            configure(it)
        })

    private fun upload(remoteAddress: String = "203.0.113.7") =
        request("POST", "/api/v2/modpacks/upload", remoteAddress)

    private class Outcome(val request: HttpServletRequest, val response: MockHttpServletResponse, val chain: RecordingChain) {
        val body: JsonNode by lazy { ObjectMapper().readTree(response.contentAsString) }
    }

    private fun UploadLimitFilter.run(request: HttpServletRequest): Outcome {
        val response = MockHttpServletResponse()
        val chain = RecordingChain()
        doFilter(request, response, chain)
        return Outcome(request, response, chain)
    }

    private fun assertPassedThroughUntouched(outcome: Outcome, what: String) {
        assertSame(outcome.request, outcome.chain.request, "$what was refused or wrapped")
        assertSame(outcome.response, outcome.chain.response, "$what had its response wrapped")
        assertNull(outcome.response.getHeader("Retry-After"), "$what was answered with Retry-After")
    }

    private fun assertRefusedBeforeTheServlet(outcome: Outcome, status: Int, retryAfter: String?) {
        assertNull(outcome.chain.request, "a refused upload reached the servlet, where its multipart body is parsed")
        assertEquals(status, outcome.response.status)
        assertEquals(retryAfter, outcome.response.getHeader("Retry-After"))
        assertEquals("*", outcome.response.getHeader("Access-Control-Allow-Origin"), "a browser on another origin cannot read the refusal")
        assertNull(outcome.response.errorMessage, "sendError forwards to /error, and ErrorRedirect answers with a ProblemDetail")
        assertTrue(outcome.response.contentType.orEmpty().startsWith("application/json"), "content type ${outcome.response.contentType}")
        assertFalse(outcome.body["success"].asBoolean())
        assertEquals("ERROR", outcome.body["status"].asText())
        assertTrue(outcome.body["modPackId"].isNull && outcome.body["runConfigId"].isNull && outcome.body["serverPackId"].isNull)
    }

    @Test
    fun anUploadOverTheLimitIsRefusedBeforeItsBodyIsRead() {
        val filter = filter(limit = 1)
        assertPassedThroughUntouched(filter.run(upload()), "the first upload")

        val refused = filter.run(upload())

        assertRefusedBeforeTheServlet(refused, 429, "3600")
        assertEquals("HOURLY_LIMIT", refused.body["rejection"].asText())
        assertEquals(3600, refused.body["retryAfterSeconds"].asLong())
        val message = refused.body["message"].asText()
        assertTrue(message.contains("1 modpack per hour") && message.contains("60 minutes"), message)
    }

    @Test
    fun anAdmittedUploadPassesThroughUnwrappedAndCountsUnderItsClientKey() {
        val filter = filter(limit = 5)

        val ipv4 = filter.run(upload("::ffff:203.0.113.7"))
        val ipv6 = filter.run(upload("2001:db8:1:2::9"))

        assertPassedThroughUntouched(ipv4, "an admitted upload")
        assertPassedThroughUntouched(ipv6, "an admitted upload")
        assertEquals(listOf("203.0.113.7", "2001:db8:1:2::/64"), store.records.map { it.first })
    }

    /** Vacuous against a filter that passes everything; it pins that nothing but an upload is counted or touched. */
    @Test
    fun onlyAnUploadIsCounted() {
        val filter = filter(limit = 1)
        for ((method, uri) in listOf(
            "GET" to "/api/v2/modpacks/upload",
            "GET" to "/api/v2/modpacks/upload/allowance",
            "POST" to "/api/v2/modpacks/generate",
            "GET" to "/api/v2/modpacks/all",
            "GET" to "/api/v2/modpacks/download/abc"
        )) {
            repeat(2) { assertPassedThroughUntouched(filter.run(request(method, uri)), "$method $uri") }
        }
        assertEquals(emptyList<Any>(), store.records, "something other than an upload was counted")
    }

    @Test
    fun theContainersNormalisedPathDecidesNotTheRawUri() {
        val filter = filter(limit = 1)
        assertPassedThroughUntouched(filter.run(upload()), "the first upload")

        val dotted = request("POST", "/api/v2/modpacks/./upload") { it.servletPath = "/api/v2/modpacks/upload" }
        val withParameter = request("POST", "/api/v2/modpacks/upload;jsessionid=abc")
        val underContextPath = request("POST", "/spc/api/v2/modpacks/upload") { it.contextPath = "/spc" }

        for (refused in listOf(dotted, withParameter, underContextPath)) {
            assertRefusedBeforeTheServlet(filter.run(refused), 429, "3600")
        }
    }

    /** Vacuous against a filter that passes everything; it pins that disabling the limit means exactly that. */
    @Test
    fun aDisabledLimitRefusesNothingAndRecordsNothing() {
        val filter = filter(enabled = false, limit = 1)

        repeat(5) { assertPassedThroughUntouched(filter.run(upload()), "an upload while the limit is off") }

        assertEquals(emptyList<Any>(), store.records)
    }

    @Test
    fun anUnreachableDatabaseRefusesTheUploadRatherThanAdmittingItUnchecked() {
        val filter = filter(admissions = UnreachableAdmissionStore())

        val refused = filter.run(upload())

        assertRefusedBeforeTheServlet(refused, 503, "60")
        assertFalse(refused.body.has("rejection"), "an unchecked limit is not a reason the client can act on")
        assertFalse(refused.body.has("retryAfterSeconds"))
    }

    @Test
    fun aPrivatePeerWithForwardedHeadersOffIsWarnedAboutOnce() {
        val filter = filter(limit = 5, forwardedHeadersHandled = false)

        filter.run(upload("10.0.0.2"))
        filter.run(upload("172.17.0.1"))

        assertEquals(1, warnings.size, "warnings: ${warnings.map { it.message.formattedMessage }}")
        val warning = warnings.single().message.formattedMessage
        assertTrue(warning.contains("10.0.0.2") && warning.contains(ForwardedHeaderHandling.STRATEGY_KEY), warning)
    }

    /** Vacuous against a filter that never warns; it pins when the warning stays quiet. */
    @Test
    fun noWarningForAPublicPeerHandledForwardedHeadersOrADisabledLimit() {
        filter(limit = 5, forwardedHeadersHandled = false).run(upload("203.0.113.7"))
        filter(limit = 5, forwardedHeadersHandled = true).run(upload("10.0.0.2"))
        filter(enabled = false, forwardedHeadersHandled = false).run(upload("10.0.0.2"))

        assertEquals(emptyList<String>(), warnings.map { it.message.formattedMessage })
    }

    @Test
    fun aBannedAddressIsRefusedBeforeTheLimitAndUsesNoSlot() {
        banStore.ban("203.0.113.7", on27th("12:30:00"))

        val refused = filter(limit = 5).run(upload())

        assertRefusedBeforeTheServlet(refused, 403, "2100")
        assertEquals("BANNED", refused.body["rejection"].asText())
        assertEquals("2027-03-27T12:30:00Z", refused.body["bannedUntil"].asText())
        assertEquals(2100, refused.body["retryAfterSeconds"].asLong())
        assertEquals(emptyList<Any>(), store.records, "a banned upload used a slot")
    }

    @Test
    fun theBanAndTheLimitAreIndependentSwitches() {
        for (banning in listOf(true, false)) {
            for (limiting in listOf(true, false)) {
                val case = "bans ${if (banning) "on" else "off"}, limit ${if (limiting) "on" else "off"}"
                store.records.clear()
                banStore.bans.clear()
                banStore.ban("203.0.113.7", on27th("12:30:00"))
                val filter = filter(enabled = limiting, limit = 1, banning = banning)

                val first = filter.run(upload())
                val second = filter.run(upload())

                when {
                    banning -> {
                        assertEquals(403, first.response.status, case)
                        assertEquals(403, second.response.status, case)
                        assertEquals(emptyList<Any>(), store.records, "$case: a banned upload used a slot")
                    }
                    limiting -> {
                        assertPassedThroughUntouched(first, "$case: the first upload")
                        assertEquals(429, second.response.status, case)
                    }
                    else -> {
                        assertPassedThroughUntouched(first, "$case: the first upload")
                        assertPassedThroughUntouched(second, "$case: the second upload")
                        assertEquals(emptyList<Any>(), store.records, "$case: something was recorded")
                    }
                }
            }
        }
    }

    @Test
    fun aBlacklistedAddressIsRefusedBeforeItsBanAndTheLimitAndUsesNoSlot() {
        banStore.ban("80.234.1.2", on27th("12:30:00"))
        val filter = filter(limit = 5, addresses = AddressLists.of(emptyList(), listOf("80.234.0.0/16")))

        val refused = filter.run(upload("80.234.1.2"))

        assertRefusedBeforeTheServlet(refused, 403, null)
        assertEquals("BLACKLISTED", refused.body["rejection"].asText(), "${refused.body}")
        assertFalse(refused.body.has("bannedUntil"), "a refusal for good named an end: ${refused.body}")
        assertFalse(refused.body.has("retryAfterSeconds"), "a refusal for good named a time to retry: ${refused.body}")
        assertEquals(emptyList<Any>(), store.records, "a blacklisted upload used a slot")
        assertPassedThroughUntouched(filter.run(upload("203.0.113.7")), "an upload the blacklist does not name")
    }

    /** The blacklist is the operator's own decision, so neither the limit's switch nor the ban's turns it off. */
    @Test
    fun theBlacklistHoldsWhateverTheLimitAndTheBansSay() {
        for (banning in listOf(true, false)) {
            for (limiting in listOf(true, false)) {
                val filter = filter(
                    enabled = limiting, banning = banning,
                    addresses = AddressLists.of(emptyList(), listOf("2.95.255.126"))
                )

                val refused = filter.run(upload("2.95.255.126"))

                assertEquals(403, refused.response.status, "bans $banning, limit $limiting")
                assertEquals("BLACKLISTED", refused.body["rejection"].asText(), "bans $banning, limit $limiting")
            }
        }
    }

    @Test
    fun aWhitelistedAddressIsNotHeldByABanButStillCountsAgainstTheLimit() {
        banStore.ban("172.9.0.1", on27th("12:30:00"))
        val filter = filter(limit = 1, addresses = AddressLists.of(listOf("172.9.0.1"), emptyList()))

        assertPassedThroughUntouched(filter.run(upload("172.9.0.1")), "a whitelisted address held by a ban")
        assertRefusedBeforeTheServlet(filter.run(upload("172.9.0.1")), 429, "3600")
    }
}
