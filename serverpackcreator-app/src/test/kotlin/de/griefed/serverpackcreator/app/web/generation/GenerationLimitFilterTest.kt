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
package de.griefed.serverpackcreator.app.web.generation

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import de.griefed.serverpackcreator.app.web.RecordingChain
import de.griefed.serverpackcreator.app.web.UntouchableRequest
import de.griefed.serverpackcreator.app.web.crosssite.CrossSiteWriteFilter
import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceFilter
import de.griefed.serverpackcreator.app.web.scan.InMemoryBanStore
import de.griefed.serverpackcreator.app.web.upload.AddressLists
import de.griefed.serverpackcreator.app.web.upload.AdmissionStore
import de.griefed.serverpackcreator.app.web.upload.HourlyLimiter
import de.griefed.serverpackcreator.app.web.upload.InMemoryAdmissionStore
import de.griefed.serverpackcreator.app.web.upload.MutableClock
import de.griefed.serverpackcreator.app.web.upload.UnreachableAdmissionStore
import de.griefed.serverpackcreator.app.web.upload.UploadBans
import de.griefed.serverpackcreator.app.web.upload.UploadLimitFilter
import de.griefed.serverpackcreator.app.web.upload.on27th
import jakarta.servlet.FilterChain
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
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import java.util.Collections

/**
 * The generation limit's filter: a generation request finding the queue full is refused before anything else, and
 * otherwise each address may request a set number of generations in any trailing hour. Both are decided before the
 * request's parameters are read. A cross-site refusal spends none of the budget, and uploads and generation requests
 * have budgets of their own.
 */
class GenerationLimitFilterTest {
    private val clock = MutableClock(on27th("11:55:00"))
    private val store = InMemoryAdmissionStore()
    private val mapper = ObjectMapper()
    private var full = false

    private val logger = LogManager.getLogger(GenerationLimitFilter::class.java) as Logger
    private val warnings: MutableList<LogEvent> = Collections.synchronizedList(mutableListOf())
    private val appender = object : AbstractAppender("generationLimitFilterTest", null, null, true, Property.EMPTY_ARRAY) {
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
        limit: Int = 10,
        admissions: AdmissionStore = store,
        forwardedHeadersHandled: Boolean = true
    ) = GenerationLimitFilter(HourlyLimiter(enabled, limit, admissions, clock), { full }, forwardedHeadersHandled, mapper)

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

    private fun generation(remoteAddress: String = "203.0.113.7") =
        request("POST", "/api/v2/modpacks/generate", remoteAddress)

    private class Outcome(val request: HttpServletRequest, val response: MockHttpServletResponse, val chain: RecordingChain) {
        val body: JsonNode by lazy { ObjectMapper().readTree(response.contentAsString) }
    }

    private fun GenerationLimitFilter.run(request: HttpServletRequest): Outcome {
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

    private fun assertRefusedBeforeTheServlet(outcome: Outcome, status: Int, retryAfter: String) {
        assertNull(outcome.chain.request, "a refused request reached the servlet")
        assertEquals(status, outcome.response.status)
        assertEquals(retryAfter, outcome.response.getHeader("Retry-After"))
        assertEquals("*", outcome.response.getHeader("Access-Control-Allow-Origin"), "a browser on another origin cannot read the refusal")
        assertNull(outcome.response.errorMessage, "sendError forwards to /error, and ErrorRedirect answers with a ProblemDetail")
        assertTrue(outcome.response.contentType.orEmpty().startsWith("application/json"), "content type ${outcome.response.contentType}")
        assertFalse(outcome.body["success"].asBoolean())
        assertEquals("ERROR", outcome.body["status"].asText())
    }

    @Test
    fun aRequestOverTheBudgetIsRefusedWithTheTimeUntilASlotFrees() {
        val filter = filter(limit = 10)
        repeat(10) { assertPassedThroughUntouched(filter.run(generation()), "request ${it + 1}") }

        val refused = filter.run(generation())

        assertRefusedBeforeTheServlet(refused, 429, "3600")
        assertEquals("HOURLY_LIMIT", refused.body["rejection"].asText())
        assertEquals(3600, refused.body["retryAfterSeconds"].asLong())
        val message = refused.body["message"].asText()
        assertTrue(message.contains("10 server pack generations per hour") && message.contains("60 minutes"), message)
        assertEquals(10, store.records.size, "a refused request was counted")
    }

    /** Each request counts for an hour from its own admission, and a request exactly an hour old no longer does. */
    @Test
    fun theBudgetCountsATrailingHourAndFreesEachSlotAnHourAfterItsRequest() {
        val filter = filter(limit = 2)
        assertPassedThroughUntouched(filter.run(generation()), "the first request")
        clock.now = on27th("12:25:00")
        assertPassedThroughUntouched(filter.run(generation()), "the second request")

        clock.now = on27th("12:54:00")
        assertRefusedBeforeTheServlet(filter.run(generation()), 429, "60")

        clock.now = on27th("12:55:00")
        assertPassedThroughUntouched(filter.run(generation()), "a request an hour after the first")
        assertRefusedBeforeTheServlet(filter.run(generation()), 429, "1800")
    }

    @Test
    fun eachAddressHasABudgetOfItsOwnAndAnIpv6NetworkSharesOne() {
        val filter = filter(limit = 1)

        assertPassedThroughUntouched(filter.run(generation("203.0.113.7")), "the first address's request")
        assertRefusedBeforeTheServlet(filter.run(generation("::ffff:203.0.113.7")), 429, "3600")
        assertPassedThroughUntouched(filter.run(generation("198.51.100.4")), "another address's request")
        assertPassedThroughUntouched(filter.run(generation("2001:db8:1:2::9")), "an IPv6 address's request")
        assertRefusedBeforeTheServlet(filter.run(generation("2001:db8:1:2::10")), 429, "3600")

        assertEquals(listOf("203.0.113.7", "198.51.100.4", "2001:db8:1:2::/64"), store.records.map { it.first })
    }

    @Test
    fun aFullQueueRefusesBeforeTheBudgetAndSpendsNoneOfIt() {
        full = true

        val refused = filter(limit = 1).run(generation())

        assertRefusedBeforeTheServlet(refused, 503, "60")
        assertEquals("QUEUE_FULL", refused.body["rejection"].asText())
        assertEquals(60, refused.body["retryAfterSeconds"].asLong())
        assertEquals(GenerationLimitRefusal.QUEUE_FULL_MESSAGE, refused.body["message"].asText())
        assertEquals(emptyList<Any>(), store.records, "a refused request spent budget")
        full = false
        assertPassedThroughUntouched(filter(limit = 1).run(generation()), "a request once the queue has room")
    }

    /** Vacuous against a filter that passes everything; it pins that nothing but a generation request is counted or refused. */
    @Test
    fun onlyAGenerationRequestIsCountedOrRefused() {
        full = true
        val filter = filter(limit = 1)
        for ((method, uri) in listOf(
            "GET" to "/api/v2/modpacks/generate",
            "POST" to "/api/v2/modpacks/upload",
            "GET" to "/api/v2/modpacks/all",
            "POST" to "/api/v2/serverpacks/vote/abc,up"
        )) {
            repeat(2) { assertPassedThroughUntouched(filter.run(request(method, uri)), "$method $uri") }
        }
        assertEquals(emptyList<Any>(), store.records, "something other than a generation request was counted")
    }

    @Test
    fun theContainersNormalisedPathDecidesNotTheRawUri() {
        val filter = filter(limit = 1)
        assertPassedThroughUntouched(filter.run(generation()), "the first request")

        val dotted = request("POST", "/api/v2/modpacks/./generate") { it.servletPath = "/api/v2/modpacks/generate" }
        val withParameter = request("POST", "/api/v2/modpacks/generate;jsessionid=abc")
        val underContextPath = request("POST", "/spc/api/v2/modpacks/generate") { it.contextPath = "/spc" }

        for (refused in listOf(dotted, withParameter, underContextPath)) {
            assertRefusedBeforeTheServlet(filter.run(refused), 429, "3600")
        }
    }

    /** Switching the budget off refuses and records nothing for it; the queue's capacity holds regardless. */
    @Test
    fun aDisabledBudgetRefusesAndRecordsNothingButAFullQueueStillRefuses() {
        val filter = filter(enabled = false, limit = 1)

        repeat(5) { assertPassedThroughUntouched(filter.run(generation()), "a request while the budget is off") }
        assertEquals(emptyList<Any>(), store.records)

        full = true
        assertRefusedBeforeTheServlet(filter.run(generation()), 503, "60")
    }

    @Test
    fun anUnreachableDatabaseRefusesTheRequestRatherThanAdmittingItUnchecked() {
        val refused = filter(admissions = UnreachableAdmissionStore()).run(generation())

        assertRefusedBeforeTheServlet(refused, 503, "60")
        assertFalse(refused.body.has("rejection"), "an unchecked budget is not a reason the client can act on")
    }

    @Test
    fun aPrivatePeerWithForwardedHeadersOffIsWarnedAboutOnce() {
        val filter = filter(forwardedHeadersHandled = false)

        filter.run(generation("10.0.0.2"))
        filter.run(generation("172.17.0.1"))

        assertEquals(1, warnings.size, "warnings: ${warnings.map { it.message.formattedMessage }}")
        val warning = warnings.single().message.formattedMessage
        assertTrue(warning.startsWith("Generation requests are limited per client address") && warning.contains("10.0.0.2"), warning)
    }

    // --- beside the other filters -----------------------------------------------------------------------------------

    /** Behind the cross-site refusal, the maintenance gate and the upload limit, so none of their refusals spends budget. */
    @Test
    fun itRunsBehindTheCrossSiteRefusalTheMaintenanceGateAndTheUploadLimit() {
        assertTrue(CrossSiteWriteFilter.ORDER < MaintenanceFilter.ORDER)
        assertTrue(MaintenanceFilter.ORDER < UploadLimitFilter.ORDER)
        assertEquals(UploadLimitFilter.ORDER + 1, GenerationLimitFilter.ORDER)
    }

    /** A cross-site generation request is refused before it spends budget, which a same-site request then has whole. */
    @Test
    fun aRefusedCrossSiteRequestSpendsNoBudget() {
        val limit = filter(limit = 1)
        fun throughBoth(fetchSite: String): Pair<MockHttpServletResponse, RecordingChain> {
            val response = MockHttpServletResponse()
            val servlet = RecordingChain()
            val request = request("POST", "/api/v2/modpacks/generate") { it.addHeader("Sec-Fetch-Site", fetchSite) }
            CrossSiteWriteFilter(mapper).doFilter(request, response, FilterChain { req, res -> limit.doFilter(req, res, servlet) })
            return response to servlet
        }

        val (refused, notReached) = throughBoth("cross-site")
        assertEquals(403, refused.status)
        assertNull(notReached.request)
        assertEquals(emptyList<Any>(), store.records, "a cross-site request spent budget")

        val (admitted, reached) = throughBoth("same-origin")
        assertEquals(200, admitted.status)
        assertNotNull(reached.request, "the same-site request was not admitted: its slot was spent")
        assertEquals(429, throughBoth("same-origin").first.status, "the budget still holds")
    }

    /** Uploads and generation requests are counted apart: neither spends the other's budget. */
    @Test
    fun uploadsAndGenerationRequestsHaveBudgetsOfTheirOwn() {
        val uploads = InMemoryAdmissionStore()
        val uploadLimit = UploadLimitFilter(
            HourlyLimiter(true, 1, uploads, clock),
            UploadBans(false, InMemoryBanStore(), clock, AddressLists.NONE),
            true,
            mapper
        )
        val generationLimit = filter(limit = 1)
        fun throughBoth(path: String): Int {
            val response = MockHttpServletResponse()
            uploadLimit.doFilter(
                request("POST", path), response, FilterChain { req, res -> generationLimit.doFilter(req, res, RecordingChain()) }
            )
            return response.status
        }

        assertEquals(200, throughBoth("/api/v2/modpacks/upload"))
        assertEquals(200, throughBoth("/api/v2/modpacks/generate"), "an upload spent the generation budget")
        assertEquals(429, throughBoth("/api/v2/modpacks/upload"))
        assertEquals(429, throughBoth("/api/v2/modpacks/generate"))

        assertEquals(1, uploads.records.size, "a generation request spent the upload budget")
        assertEquals(1, store.records.size, "an upload spent the generation budget")
    }
}
