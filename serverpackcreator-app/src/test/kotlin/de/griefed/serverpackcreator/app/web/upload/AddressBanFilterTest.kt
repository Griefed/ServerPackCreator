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
import de.griefed.serverpackcreator.app.web.crosssite.CrossSiteWriteFilter
import de.griefed.serverpackcreator.app.web.generation.GenerationLimitFilter
import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceFilter
import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceGate
import de.griefed.serverpackcreator.app.web.modpack.ModPackController
import de.griefed.serverpackcreator.app.web.modpack.ModPackService
import de.griefed.serverpackcreator.app.web.scan.InMemoryBanStore
import de.griefed.serverpackcreator.app.web.scan.UploadIntake
import de.griefed.serverpackcreator.app.web.serverpack.runconfiguration.RunConfigurationService
import de.griefed.serverpackcreator.app.web.task.TaskExecutionServiceImpl
import io.mockk.mockk
import io.mockk.verify
import jakarta.servlet.Filter
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.test.web.servlet.result.MockMvcResultMatchers
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

/**
 * The address ban across the whole API: an address the blacklist names, or one a ban holds, is refused every request
 * under `/api/`, writes and reads alike, before anything reads the request or spends a budget. Open stay the routes that
 * tell a client about its own standing, the allowance and an upload's progress, and the CORS preflights. The web app
 * outside `/api/` stays open too. The address is the container's resolved remote address, never a header.
 */
class AddressBanFilterTest {
    private val clock = MutableClock(on27th("11:55:00"))
    private val banStore = InMemoryBanStore()
    private val mapper = ObjectMapper()

    private val banned = "203.0.113.7"
    private val blacklisted = "80.234.1.2"
    private val clean = "198.51.100.4"
    private val bannedUntil: Instant = on27th("12:30:00")

    private fun bans(enabled: Boolean = true, whitelist: List<String> = emptyList()) = UploadBans(
        enabled, banStore, clock, AddressLists.of(whitelist, listOf("80.234.0.0/16"))
    )

    private fun filter(bans: UploadBans = bans()) = AddressBanFilter(bans, mapper)

    private fun request(
        method: String,
        uri: String,
        remoteAddress: String,
        configure: (MockHttpServletRequest) -> Unit = {}
    ): HttpServletRequest = UntouchableRequest(MockHttpServletRequest(method, uri).also {
        it.remoteAddr = remoteAddress
        configure(it)
    })

    private class Outcome(val request: HttpServletRequest, val response: MockHttpServletResponse, val chain: RecordingChain) {
        val body: JsonNode by lazy { ObjectMapper().readTree(response.contentAsString) }
    }

    private fun Filter.run(request: HttpServletRequest): Outcome {
        val response = MockHttpServletResponse()
        val chain = RecordingChain()
        doFilter(request, response, chain)
        return Outcome(request, response, chain)
    }

    private fun assertPassedThroughUntouched(outcome: Outcome, what: String) {
        assertSame(outcome.request, outcome.chain.request, "$what was refused or wrapped")
        assertSame(outcome.response, outcome.chain.response, "$what had its response wrapped")
    }

    private fun assertRefused(outcome: Outcome, status: Int, rejection: String?, what: String) {
        assertNull(outcome.chain.request, "$what reached the servlet")
        assertEquals(status, outcome.response.status, what)
        assertEquals("*", outcome.response.getHeader("Access-Control-Allow-Origin"), "$what: another origin cannot read it")
        assertNull(outcome.response.errorMessage, "$what: sendError forwards to /error")
        assertTrue(outcome.response.contentType.orEmpty().startsWith("application/json"), "$what: ${outcome.response.contentType}")
        assertFalse(outcome.body["success"].asBoolean(), what)
        assertEquals(rejection, outcome.body["rejection"]?.asText(), what)
    }

    /** Every kind of API request a client makes: the three writes, reads, downloads, and a write route not yet written. */
    private val apiRequests = listOf(
        "POST" to "/api/v2/modpacks/upload",
        "POST" to "/api/v2/modpacks/generate",
        "POST" to "/api/v2/serverpacks/vote/abc&up",
        "GET" to "/api/v2/modpacks/all",
        "GET" to "/api/v2/serverpacks/download/abc",
        "HEAD" to "/api/v2/modpacks/download/abc",
        "GET" to "/api/v2/settings",
        "GET" to "/api/v2/events/all",
        "PUT" to "/api/v2/runconfigs/abc",
        "DELETE" to "/api/v2/modpacks/abc"
    )

    @Test
    fun aBlacklistedAddressIsRefusedEveryApiRequestForGood() {
        for ((method, uri) in apiRequests) {
            val refused = filter().run(request(method, uri, blacklisted))

            assertRefused(refused, 403, "BLACKLISTED", "$method $uri")
            assertNull(refused.response.getHeader("Retry-After"), "$method $uri: a refusal for good named a time to retry")
            assertFalse(refused.body.has("bannedUntil"), "$method $uri: a refusal for good named an end")
        }
    }

    @Test
    fun aBannedAddressIsRefusedEveryApiRequestUntilItsBanEnds() {
        banStore.ban(banned, bannedUntil)
        val filter = filter()

        for ((method, uri) in apiRequests) {
            val refused = filter.run(request(method, uri, banned))

            assertRefused(refused, 403, "BANNED", "$method $uri")
            assertEquals("2100", refused.response.getHeader("Retry-After"), "$method $uri")
            assertEquals("2027-03-27T12:30:00Z", refused.body["bannedUntil"].asText(), "$method $uri")
            assertEquals(2100, refused.body["retryAfterSeconds"].asLong(), "$method $uri")
        }

        clock.now = bannedUntil
        for ((method, uri) in apiRequests) {
            assertPassedThroughUntouched(filter.run(request(method, uri, banned)), "$method $uri once the ban ended")
        }
    }

    @Test
    fun anAddressNeitherBannedNorBlacklistedPassesUntouched() {
        banStore.ban(banned, bannedUntil)
        for ((method, uri) in apiRequests) {
            assertPassedThroughUntouched(filter().run(request(method, uri, clean)), "$method $uri")
        }
    }

    /**
     * The allowance says until when a ban holds, an upload's progress carries the answer that created the ban, and a
     * preflight lets a client on another origin read the refusal that follows; all three stay open to every address.
     */
    @Test
    fun theRoutesThatTellAClientItsStandingAndPreflightsStayOpen() {
        banStore.ban(banned, bannedUntil)
        for (address in listOf(banned, blacklisted)) {
            for ((method, uri) in listOf(
                "GET" to "/api/v2/modpacks/upload/allowance",
                "GET" to "/api/v2/modpacks/upload/0f6c2a9e-81d4-4c1b-9d0e-3b5a7c2e1f40",
                "OPTIONS" to "/api/v2/modpacks/generate"
            )) {
                assertPassedThroughUntouched(filter().run(request(method, uri, address)), "$method $uri from $address")
            }
            assertRefused(
                filter().run(request("POST", "/api/v2/modpacks/upload/allowance", address)), 403,
                if (address == banned) "BANNED" else "BLACKLISTED", "a POST to the allowance from $address"
            )
        }
    }

    /** The page itself and everything outside `/api/` loads for every address, so it can show the refusals. */
    @Test
    fun theWebAppOutsideTheApiStaysOpen() {
        banStore.ban(banned, bannedUntil)
        for (uri in listOf("/", "/index.html", "/assets/index-abc.js", "/downloads", "/error", "/apiary")) {
            assertPassedThroughUntouched(filter().run(request("GET", uri, banned)), "GET $uri")
            assertPassedThroughUntouched(filter().run(request("GET", uri, blacklisted)), "GET $uri")
        }
    }

    @Test
    fun theContainersNormalisedPathDecidesNotTheRawUri() {
        val dotted = request("GET", "/api/v2/./modpacks/all", blacklisted) { it.servletPath = "/api/v2/modpacks/all" }
        val withParameter = request("GET", "/api/v2/modpacks/all;jsessionid=abc", blacklisted)
        val underContextPath = request("GET", "/spc/api/v2/modpacks/all", blacklisted) { it.contextPath = "/spc" }

        for (refused in listOf(dotted, withParameter, underContextPath)) {
            assertRefused(filter().run(refused), 403, "BLACKLISTED", refused.requestURI)
        }
    }

    /** Only the address the container resolved decides; a header naming another one, either way, changes nothing. */
    @Test
    fun aForwardedHeaderDecidesNothing() {
        banStore.ban(banned, bannedUntil)
        val claims: (MockHttpServletRequest, String) -> Unit = { request, address ->
            request.addHeader("X-Forwarded-For", address)
            request.addHeader("Forwarded", "for=$address")
            request.addHeader("X-Real-IP", address)
        }

        assertRefused(
            filter().run(request("GET", "/api/v2/modpacks/all", banned) { claims(it, clean) }), 403, "BANNED",
            "a banned address claiming a clean one"
        )
        assertPassedThroughUntouched(
            filter().run(request("GET", "/api/v2/modpacks/all", clean) { claims(it, blacklisted) }),
            "a clean address claiming a blacklisted one"
        )
    }

    @Test
    fun aWhitelistedAddressIsNeverHeldByAStoredBan() {
        banStore.ban(banned, bannedUntil)

        assertPassedThroughUntouched(
            filter(bans(whitelist = listOf(banned))).run(request("POST", "/api/v2/modpacks/generate", banned)),
            "a whitelisted address with a stored ban"
        )
    }

    /** Bans switched off enforce no stored ban; the blacklist is the operator's own decision and holds regardless. */
    @Test
    fun withBansOffNoBanHoldsButTheBlacklistDoes() {
        banStore.ban(banned, bannedUntil)
        val filter = filter(bans(enabled = false))

        assertPassedThroughUntouched(filter.run(request("POST", "/api/v2/modpacks/generate", banned)), "a ban while bans are off")
        assertRefused(filter.run(request("POST", "/api/v2/modpacks/generate", blacklisted)), 403, "BLACKLISTED", "the blacklist")
    }

    /** A ban that cannot be checked refuses rather than admits; the blacklist, kept in memory, still answers. */
    @Test
    fun anUncheckableBanRefusesTheRequest() {
        val unreachable = object : UploadBanStore {
            override fun bannedUntil(clientKey: String, now: Instant): Instant? = throw IllegalStateException("database unreachable")
            override fun ban(clientKey: String, until: Instant) = throw IllegalStateException("database unreachable")
        }
        val filter = filter(UploadBans(true, unreachable, clock, AddressLists.of(emptyList(), listOf("80.234.0.0/16"))))

        val unchecked = filter.run(request("GET", "/api/v2/modpacks/all", clean))
        assertRefused(unchecked, 503, null, "an unchecked request")
        assertEquals("60", unchecked.response.getHeader("Retry-After"))
        assertRefused(filter.run(request("GET", "/api/v2/modpacks/all", blacklisted)), 403, "BLACKLISTED", "the blacklist")
    }

    // --- beside the other filters -----------------------------------------------------------------------------------

    @Test
    fun itRunsBehindTheCrossSiteRefusalAndTheMaintenanceGateAndAheadOfBothLimits() {
        assertTrue(CrossSiteWriteFilter.ORDER < MaintenanceFilter.ORDER)
        assertEquals(MaintenanceFilter.ORDER + 1, AddressBanFilter.ORDER)
        assertEquals(AddressBanFilter.ORDER + 1, UploadLimitFilter.ORDER)
        assertEquals(UploadLimitFilter.ORDER + 1, GenerationLimitFilter.ORDER)
    }

    /** The filters in the order they are registered, ending in [servlet]. */
    private fun chain(vararg filters: Filter, servlet: RecordingChain): FilterChain =
        filters.foldRight(servlet as FilterChain) { filter, next -> FilterChain { request, response -> filter.doFilter(request, response, next) } }

    /**
     * A banned or blacklisted address spends no upload slot and no generation budget, and the generation queue is not
     * even asked whether it is full; a clean address is still held to both limits behind the ban.
     */
    @Test
    fun aRefusedAddressSpendsNoBudgetAndTheQueueIsNotAsked() {
        banStore.ban(banned, bannedUntil)
        val uploads = InMemoryAdmissionStore()
        val generations = InMemoryAdmissionStore()
        val queueAsked = AtomicInteger()
        val limits = listOf(
            filter(),
            UploadLimitFilter(HourlyLimiter(true, 1, uploads, clock), true, mapper),
            GenerationLimitFilter(HourlyLimiter(true, 1, generations, clock), { queueAsked.incrementAndGet(); false }, true, mapper)
        ).toTypedArray()
        fun through(path: String, address: String): Pair<MockHttpServletResponse, RecordingChain> {
            val response = MockHttpServletResponse()
            val servlet = RecordingChain()
            chain(*limits, servlet = servlet).doFilter(request("POST", path, address), response)
            return response to servlet
        }

        for (address in listOf(banned, blacklisted)) {
            for (path in listOf("/api/v2/modpacks/upload", "/api/v2/modpacks/generate")) {
                val (refused, servlet) = through(path, address)
                assertEquals(403, refused.status, "$path from $address")
                assertNull(servlet.request, "$path from $address reached the servlet")
            }
        }
        assertEquals(emptyList<Any>(), uploads.records + generations.records, "a refused address spent a budget")
        assertEquals(0, queueAsked.get(), "the queue was asked about a refused address")

        assertNotNull(through("/api/v2/modpacks/generate", clean).second.request)
        assertEquals(429, through("/api/v2/modpacks/generate", clean).first.status, "the generation budget no longer holds")
        assertNotNull(through("/api/v2/modpacks/upload", clean).second.request)
        assertEquals(429, through("/api/v2/modpacks/upload", clean).first.status, "the upload limit no longer holds")
    }

    /** One upload through the ban and then the upload limit, from [address]; the status it was answered with. */
    private fun uploadThrough(limits: Array<Filter>, address: String): Int {
        val response = MockHttpServletResponse()
        chain(*limits, servlet = RecordingChain()).doFilter(request("POST", "/api/v2/modpacks/upload", address), response)
        return response.status
    }

    /** A whitelisted address held by a stored ban passes the ban, and still counts against the upload limit behind it. */
    @Test
    fun aWhitelistedAddressPassesItsBanButStillCountsAgainstTheUploadLimit() {
        banStore.ban(banned, bannedUntil)
        val limits = arrayOf<Filter>(
            filter(bans(whitelist = listOf(banned))),
            UploadLimitFilter(HourlyLimiter(true, 1, InMemoryAdmissionStore(), clock), true, mapper)
        )

        assertEquals(200, uploadThrough(limits, banned))
        assertEquals(429, uploadThrough(limits, banned))
    }

    /** The ban and the upload limit are switched apart: either refuses on its own, and with both off nothing is counted. */
    @Test
    fun theBanAndTheUploadLimitAreIndependentSwitches() {
        for (banning in listOf(true, false)) {
            for (limiting in listOf(true, false)) {
                val case = "bans ${if (banning) "on" else "off"}, limit ${if (limiting) "on" else "off"}"
                banStore.bans.clear()
                banStore.ban(banned, bannedUntil)
                val uploads = InMemoryAdmissionStore()
                val limits = arrayOf<Filter>(
                    filter(bans(enabled = banning)),
                    UploadLimitFilter(HourlyLimiter(limiting, 1, uploads, clock), true, mapper)
                )

                val answers = listOf(uploadThrough(limits, banned), uploadThrough(limits, banned))

                when {
                    banning -> assertEquals(listOf(403, 403), answers, case)
                    limiting -> assertEquals(listOf(200, 429), answers, case)
                    else -> assertEquals(listOf(200, 200), answers, case)
                }
                if (banning || !limiting) {
                    assertEquals(emptyList<Any>(), uploads.records, "$case: an upload was counted")
                }
            }
        }
    }

    /** A write from another website is refused as that, before the ban is looked up, whoever sends it. */
    @Test
    fun aCrossSiteWriteFromABannedAddressIsRefusedAsCrossSite() {
        banStore.ban(banned, bannedUntil)
        val servlet = RecordingChain()
        val response = MockHttpServletResponse()

        chain(CrossSiteWriteFilter(mapper), filter(), servlet = servlet).doFilter(
            request("POST", "/api/v2/modpacks/generate", banned) { it.addHeader("Sec-Fetch-Site", "cross-site") }, response
        )

        assertEquals(403, response.status)
        assertEquals("CROSS_SITE", ObjectMapper().readTree(response.contentAsString)["rejection"].asText())
        assertNull(servlet.request)
    }

    /** A banned generation request is refused before the controller looks up a modpack, stores a configuration or queues. */
    @Test
    fun aBannedGenerationIsRefusedBeforeAnythingIsStoredOrQueued() {
        banStore.ban(banned, bannedUntil)
        val modpackService: ModPackService = mockk()
        val runConfigurationService: RunConfigurationService = mockk()
        val taskExecutionService: TaskExecutionServiceImpl = mockk()
        val mockMvc = MockMvcBuilders.standaloneSetup(
            ModPackController(modpackService, runConfigurationService, taskExecutionService, MaintenanceGate(), mockk<UploadIntake>())
        ).addFilters<org.springframework.test.web.servlet.setup.StandaloneMockMvcBuilder>(filter()).build()

        mockMvc.perform(
            MockMvcRequestBuilders.post("/api/v2/modpacks/generate")
                .with { request -> request.remoteAddr = banned; request }
                .param("modPackID", "modpack1")
                .param("minecraftVersion", "1.20.1")
                .param("modloader", "Forge")
                .param("modloaderVersion", "47.2.0")
                .param("startArgs", "")
                .param("clientMods", "")
                .param("whiteListMods", "")
        ).andExpect(MockMvcResultMatchers.status().isForbidden)
            .andExpect(MockMvcResultMatchers.jsonPath("$.rejection").value("BANNED"))

        verify(exactly = 0) { modpackService.getModpack(any()) }
        verify(exactly = 0) { runConfigurationService.createRunConfig(any(), any(), any(), any(), any(), any()) }
        verify(exactly = 0) { taskExecutionService.admit(any(), any()) }
    }
}
