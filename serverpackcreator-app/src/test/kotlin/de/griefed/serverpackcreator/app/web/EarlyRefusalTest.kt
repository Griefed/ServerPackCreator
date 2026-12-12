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
package de.griefed.serverpackcreator.app.web

import com.fasterxml.jackson.databind.ObjectMapper
import de.griefed.serverpackcreator.app.web.modpack.ModPackController
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.web.bind.annotation.CrossOrigin

/**
 * A refusal [EarlyRefusal] writes never reaches Spring's CORS handling, which runs for the controller, so it has to carry
 * the origin header the guarded routes declare: without it a browser on another origin sees a bare network error
 * instead of the refusal.
 */
class EarlyRefusalTest {

    @Test
    fun aRefusalAllowsTheOriginsItsRoutesDeclare() {
        val declared = ModPackController::class.java.getAnnotation(CrossOrigin::class.java).origins.toList()
        val response = MockHttpServletResponse()

        EarlyRefusal.write(response, ObjectMapper(), HttpStatus.TOO_MANY_REQUESTS, 60, mapOf("message" to "refused"))

        assertEquals(declared, listOf(response.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)))
    }

    /** A refusal for good has no time to retry after, and a `Retry-After` would tell a client to try again anyway. */
    @Test
    fun aRefusalWithoutATimeToRetryCarriesNoRetryAfter() {
        val response = MockHttpServletResponse()

        EarlyRefusal.write(response, ObjectMapper(), HttpStatus.FORBIDDEN, null, mapOf("message" to "refused"))

        assertEquals(403, response.status)
        assertNull(response.getHeader(HttpHeaders.RETRY_AFTER), "Retry-After: ${response.getHeader(HttpHeaders.RETRY_AFTER)}")
        assertEquals("*", response.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN))
    }
}
