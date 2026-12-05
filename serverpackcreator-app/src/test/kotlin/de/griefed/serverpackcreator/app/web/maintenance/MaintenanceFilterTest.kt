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
package de.griefed.serverpackcreator.app.web.maintenance

import com.fasterxml.jackson.databind.ObjectMapper
import jakarta.servlet.FilterChain
import jakarta.servlet.ServletInputStream
import jakarta.servlet.ServletRequest
import jakarta.servlet.ServletResponse
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletRequestWrapper
import jakarta.servlet.http.Part
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import java.io.BufferedReader
import java.time.Duration
import java.util.Enumeration

/**
 * [MaintenanceFilter] refuses an upload or a generation request that arrives during maintenance before anything reads
 * its body, and leaves every other request alone.
 *
 * "Before the body is read" is checked twice: the request fails the test if anything reads its body or parameters, and
 * the chain records whether the servlet was reached, which is where `DispatcherServlet` would parse a multipart body.
 * Moving the check into an interceptor or a controller lets the request reach the servlet, and fails here.
 */
class MaintenanceFilterTest {
    private val gate = MaintenanceGate()
    private val filter = MaintenanceFilter(gate, ObjectMapper())

    /** Records whether, and with what, the rest of the chain was reached. */
    private class RecordingChain : FilterChain {
        var request: ServletRequest? = null
        var response: ServletResponse? = null

        override fun doFilter(request: ServletRequest, response: ServletResponse) {
            this.request = request
            this.response = response
        }
    }

    /** A request that fails the test as soon as anything reads its body or its parameters. */
    private class UntouchableRequest(delegate: HttpServletRequest) : HttpServletRequestWrapper(delegate) {
        override fun getInputStream(): ServletInputStream = fail("the body was read")
        override fun getReader(): BufferedReader = fail("the body was read")
        override fun getParameter(name: String?): String = fail("a parameter was read, which parses the body")
        override fun getParameterMap(): MutableMap<String, Array<String>> = fail("the parameters were read")
        override fun getParameterNames(): Enumeration<String> = fail("the parameters were read")
        override fun getParameterValues(name: String?): Array<String> = fail("a parameter was read")
        override fun getParts(): MutableCollection<Part> = fail("the multipart body was parsed")
        override fun getPart(name: String?): Part = fail("the multipart body was parsed")
    }

    private fun request(method: String, uri: String, configure: (MockHttpServletRequest) -> Unit = {}) =
        UntouchableRequest(MockHttpServletRequest(method, uri).also(configure))

    /** Run the filter over [request] while maintenance holds the gate. */
    private fun duringMaintenance(
        request: HttpServletRequest,
        response: MockHttpServletResponse,
        chain: RecordingChain
    ) {
        gate.closeFor(Duration.ofSeconds(1)) {
            filter.doFilter(request, response, chain)
            true
        }
    }

    private fun assertRefused(response: MockHttpServletResponse, chain: RecordingChain) {
        assertNull(chain.request, "a refused request reached the servlet, where its multipart body is parsed")
        assertEquals(503, response.status)
        assertEquals(MaintenanceRefusal.RETRY_AFTER_SECONDS.toString(), response.getHeader("Retry-After"))
        assertNull(response.errorMessage, "sendError forwards to /error, and ErrorRedirect answers with a ProblemDetail")
        assertTrue(response.contentType.orEmpty().startsWith("application/json"), "content type ${response.contentType}")
        val body = ObjectMapper().readTree(response.contentAsString)
        assertEquals(false, body["success"].asBoolean())
        assertEquals("ERROR", body["status"].asText())
        assertEquals(MaintenanceRefusal.MESSAGE, body["message"].asText())
    }

    @Test
    fun anUploadArrivingDuringMaintenanceIsRefusedBeforeItsBodyIsRead() {
        val response = MockHttpServletResponse()
        val chain = RecordingChain()

        duringMaintenance(request("POST", "/api/v2/modpacks/upload"), response, chain)

        assertRefused(response, chain)
    }

    @Test
    fun aGenerationRequestArrivingDuringMaintenanceIsRefused() {
        val response = MockHttpServletResponse()
        val chain = RecordingChain()

        duringMaintenance(request("POST", "/api/v2/modpacks/generate"), response, chain)

        assertRefused(response, chain)
    }

    @Test
    fun theContainersNormalisedPathDecidesNotTheRawUri() {
        val response = MockHttpServletResponse()
        val chain = RecordingChain()

        duringMaintenance(
            request("POST", "/api/v2/modpacks/./upload") { it.servletPath = "/api/v2/modpacks/upload" },
            response,
            chain
        )

        assertRefused(response, chain)
    }

    @Test
    fun pathParametersAndAContextPathDoNotHideAGuardedRoute() {
        val withParameter = MockHttpServletResponse()
        val chain = RecordingChain()
        duringMaintenance(request("POST", "/api/v2/modpacks/upload;jsessionid=abc"), withParameter, chain)
        assertRefused(withParameter, chain)

        val underContextPath = MockHttpServletResponse()
        val secondChain = RecordingChain()
        duringMaintenance(
            request("POST", "/spc/api/v2/modpacks/generate") { it.contextPath = "/spc" },
            underContextPath,
            secondChain
        )
        assertRefused(underContextPath, secondChain)
    }

    @Test
    fun otherRequestsPassThroughUntouchedDuringMaintenance() {
        for ((method, uri) in listOf(
            "GET" to "/api/v2/modpacks/all",
            "GET" to "/api/v2/settings/current",
            "GET" to "/api/v2/modpacks/upload"
        )) {
            val request = request(method, uri)
            val response = MockHttpServletResponse()
            val chain = RecordingChain()

            duringMaintenance(request, response, chain)

            assertSame(request, chain.request, "$method $uri was refused or wrapped during maintenance")
            assertSame(response, chain.response, "$method $uri had its response wrapped")
            assertNull(response.getHeader("Retry-After"))
        }
    }

    @Test
    fun everyRequestPassesThroughUntouchedWhileTheGateIsOpen() {
        val request = request("POST", "/api/v2/modpacks/upload")
        val response = MockHttpServletResponse()
        val chain = RecordingChain()

        filter.doFilter(request, response, chain)

        assertSame(request, chain.request, "nothing may wrap the request on the admit path")
        assertSame(response, chain.response, "nothing may wrap the response stream (downloads stream through it)")
        assertEquals(200, response.status)
    }
}
