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
package de.griefed.serverpackcreator.app.web.crosssite

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import de.griefed.serverpackcreator.app.web.RecordingChain
import de.griefed.serverpackcreator.app.web.UntouchableRequest
import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceFilter
import de.griefed.serverpackcreator.app.web.scan.InMemoryBanStore
import de.griefed.serverpackcreator.app.web.upload.AddressLists
import de.griefed.serverpackcreator.app.web.upload.InMemoryAdmissionStore
import de.griefed.serverpackcreator.app.web.upload.MutableClock
import de.griefed.serverpackcreator.app.web.upload.UploadBans
import de.griefed.serverpackcreator.app.web.upload.UploadLimitFilter
import de.griefed.serverpackcreator.app.web.upload.UploadLimiter
import de.griefed.serverpackcreator.app.web.upload.on27th
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse

/**
 * Who may write: a browser's request from another site is refused on the three write routes, before the request's body
 * or parameters are read and before any address-based check, and every other request passes through untouched. The
 * decision rests on `Sec-Fetch-Site` alone, which a page cannot set, never on a header a client may forge.
 */
class CrossSiteWriteFilterTest {
    private val mapper = ObjectMapper()
    private val writeRoutes = listOf("/api/v2/modpacks/upload", "/api/v2/modpacks/generate", "/api/v2/serverpacks/vote/abc123&up")

    private fun request(
        uri: String,
        method: String = "POST",
        vararg fetchSite: String,
        configure: (MockHttpServletRequest) -> Unit = {}
    ): HttpServletRequest = UntouchableRequest(MockHttpServletRequest(method, uri).also { request ->
        request.remoteAddr = "203.0.113.7"
        fetchSite.forEach { value -> request.addHeader("Sec-Fetch-Site", value) }
        configure(request)
    })

    private class Outcome(val request: HttpServletRequest, val response: MockHttpServletResponse, val chain: RecordingChain) {
        val body: JsonNode by lazy { ObjectMapper().readTree(response.contentAsString) }
    }

    private fun run(request: HttpServletRequest): Outcome {
        val response = MockHttpServletResponse()
        val chain = RecordingChain()
        CrossSiteWriteFilter(mapper).doFilter(request, response, chain)
        return Outcome(request, response, chain)
    }

    private fun assertPassedThrough(outcome: Outcome, what: String) {
        assertSame(outcome.request, outcome.chain.request, "$what was refused or wrapped")
        assertSame(outcome.response, outcome.chain.response, "$what had its response wrapped")
        assertEquals(200, outcome.response.status, what)
    }

    private fun assertRefused(outcome: Outcome, what: String) {
        assertNull(outcome.chain.request, "$what reached the servlet")
        assertEquals(403, outcome.response.status, what)
        assertNull(outcome.response.getHeader("Retry-After"), "no wait changes a cross-site refusal: $what")
        assertEquals("*", outcome.response.getHeader("Access-Control-Allow-Origin"), "the refusal is unreadable cross-origin: $what")
        assertNull(outcome.response.errorMessage, "sendError forwards to /error, and ErrorRedirect answers with a ProblemDetail")
        assertTrue(outcome.response.contentType.orEmpty().startsWith("application/json"), "content type ${outcome.response.contentType}")
        assertFalse(outcome.body["success"].asBoolean(), what)
        assertEquals("ERROR", outcome.body["status"].asText(), what)
        assertEquals("CROSS_SITE", outcome.body["rejection"].asText(), what)
    }

    @Test
    fun aCrossSitePostToAnyWriteRouteIsRefusedBeforeItIsRead() {
        for (route in writeRoutes) {
            assertRefused(run(request(route, "POST", "cross-site")), route)
        }
    }

    /** The SPA's own requests, a sibling host of the same site, a typed address or bookmark, and clients outside a browser. */
    @Test
    fun everyOtherFetchSiteAndAMissingOnePassThrough() {
        for (route in writeRoutes) {
            for (site in listOf("same-origin", "same-site", "none")) {
                assertPassedThrough(run(request(route, "POST", site)), "$site to $route")
            }
            assertPassedThrough(run(request(route, "POST")), "no Sec-Fetch-Site to $route")
        }
    }

    /**
     * Only a browser sends the header, and only ever as one of four tokens, so a value that is none of them came from a
     * client the header cannot constrain: it passes as a missing one does. The token itself is matched whatever its case,
     * and among several values or list items, any `cross-site` refuses.
     */
    @Test
    fun aMalformedFetchSitePassesUnlessItNamesCrossSite() {
        for (route in writeRoutes) {
            for (malformed in listOf("", "bogus", "cross-site-ish", "same-origin;cross")) {
                assertPassedThrough(run(request(route, "POST", malformed)), "'$malformed' to $route")
            }
            assertRefused(run(request(route, "POST", "CROSS-SITE")), "upper case to $route")
            assertRefused(run(request(route, "POST", " cross-site ")), "padded to $route")
            assertRefused(run(request(route, "POST", "same-origin, cross-site")), "a list to $route")
            assertRefused(run(request(route, "POST", "same-origin", "cross-site")), "two headers to $route")
        }
    }

    /** The path the container routes by decides, so neither a dot segment, a path parameter nor a context path evades it. */
    @Test
    fun theContainersNormalisedPathDecidesNotTheRawUri() {
        val dotted = request("/api/v2/./modpacks/upload", "POST", "cross-site") { it.servletPath = "/api/v2/modpacks/upload" }
        val withParameter = request("/api/v2/modpacks/upload;jsessionid=abc", "POST", "cross-site")
        val underContextPath = request("/spc/api/v2/modpacks/generate", "POST", "cross-site") { it.contextPath = "/spc" }

        for (refused in listOf(dotted, withParameter, underContextPath)) {
            assertRefused(run(refused), refused.requestURI)
        }
    }

    /** Reads stay open to other sites, as `CORS *` intends, and nothing else is guarded. */
    @Test
    fun onlyTheThreeWriteRoutesAreGuarded() {
        for ((method, uri) in listOf(
            "GET" to "/api/v2/modpacks/all",
            "GET" to "/api/v2/serverpacks/download/abc123",
            "GET" to "/api/v2/serverpacks/vote/abc123&up",
            "POST" to "/api/v2/modpacks/elsewhere",
            "GET" to "/api/v2/modpacks/upload/allowance"
        )) {
            assertPassedThrough(run(request(uri, method, "cross-site")), "$method $uri")
        }
    }

    /** A forged forwarding header claims a local client; the decision never reads one. */
    @Test
    fun forwardingHeadersDoNotChangeTheDecision() {
        val forged = request("/api/v2/modpacks/upload", "POST", "cross-site") { request ->
            request.addHeader("Forwarded", "for=127.0.0.1;host=localhost;proto=https")
            request.addHeader("X-Forwarded-For", "127.0.0.1")
            request.addHeader("X-Forwarded-Host", "localhost")
            request.addHeader("Origin", "http://localhost:8080")
        }
        assertRefused(run(forged), "a cross-site upload claiming a local origin")
    }

    /** Ahead of the maintenance gate and the upload limit, so a refused cross-site write costs no slot and no wait. */
    @Test
    fun itRunsBeforeTheMaintenanceGateAndTheUploadLimit() {
        assertTrue(CrossSiteWriteFilter.ORDER < MaintenanceFilter.ORDER)
        assertTrue(MaintenanceFilter.ORDER < UploadLimitFilter.ORDER)
    }

    /** A refused cross-site upload uses none of its address's hourly allowance, which a same-site upload then has whole. */
    @Test
    fun aRefusedCrossSiteUploadUsesNoSlot() {
        val clock = MutableClock(on27th("11:55:00"))
        val limit = UploadLimitFilter(
            UploadLimiter(true, 1, InMemoryAdmissionStore(), clock),
            UploadBans(true, InMemoryBanStore(), clock, AddressLists.NONE),
            true,
            mapper
        )
        fun throughBoth(request: HttpServletRequest): Pair<MockHttpServletResponse, RecordingChain> {
            val response = MockHttpServletResponse()
            val servlet = RecordingChain()
            CrossSiteWriteFilter(mapper).doFilter(request, response, FilterChain { req, res -> limit.doFilter(req, res, servlet) })
            return response to servlet
        }

        val (refused, notReached) = throughBoth(request("/api/v2/modpacks/upload", "POST", "cross-site"))
        assertEquals(403, refused.status)
        assertNull(notReached.request)
        val (admitted, reached) = throughBoth(request("/api/v2/modpacks/upload", "POST", "same-origin"))
        assertEquals(200, admitted.status)
        assertTrue(reached.request != null, "the same-site upload was not admitted: its slot was spent")
        assertEquals(429, throughBoth(request("/api/v2/modpacks/upload", "POST", "same-origin")).first.status, "the limit still holds")
    }
}
