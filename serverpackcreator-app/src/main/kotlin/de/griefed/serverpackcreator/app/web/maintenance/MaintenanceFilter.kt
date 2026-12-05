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
import jakarta.servlet.Filter
import jakarta.servlet.FilterChain
import jakarta.servlet.ServletRequest
import jakarta.servlet.ServletResponse
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.core.Ordered
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType

/**
 * Refuses an upload or a generation request while maintenance runs, before the servlet container reads its body.
 *
 * It writes the refusal itself (status, `Retry-After` and [MaintenanceRefusal]'s body) and never calls `sendError`,
 * whose forward to `/error` would replace that body with `ErrorRedirect`'s `ProblemDetail`. Every other request, and
 * every request while the gate is open, passes through unwrapped: the download routes stream through this response.
 */
class MaintenanceFilter(
    private val gate: MaintenanceGate,
    private val objectMapper: ObjectMapper
) : Filter {

    override fun doFilter(request: ServletRequest, response: ServletResponse, chain: FilterChain) {
        if (gate.isClosed && request is HttpServletRequest && response is HttpServletResponse && isGuarded(request)) {
            refuse(response)
            return
        }
        chain.doFilter(request, response)
    }

    private fun isGuarded(request: HttpServletRequest): Boolean =
        request.method == HttpMethod.POST.name() && pathOf(request) in GUARDED_PATHS

    /**
     * The path the request is routed by. The container's servlet path is decoded, normalised and free of path
     * parameters; it is empty only where nothing mapped the request yet, and then the raw URI stands in.
     */
    private fun pathOf(request: HttpServletRequest): String {
        val mapped = request.servletPath + (request.pathInfo ?: "")
        if (mapped.isNotEmpty()) {
            return mapped
        }
        return request.requestURI.removePrefix(request.contextPath).substringBefore(';')
    }

    private fun refuse(response: HttpServletResponse) {
        response.status = MaintenanceRefusal.STATUS.value()
        response.setHeader(HttpHeaders.RETRY_AFTER, MaintenanceRefusal.RETRY_AFTER_SECONDS.toString())
        response.contentType = MediaType.APPLICATION_JSON_VALUE
        response.characterEncoding = Charsets.UTF_8.name()
        objectMapper.writeValue(response.outputStream, MaintenanceRefusal.body())
    }

    companion object {
        /** Ahead of every filter that could read request parameters, and so the body. */
        const val ORDER = Ordered.HIGHEST_PRECEDENCE + 1

        /** The routes whose requests write: an upload and a generation request. */
        val GUARDED_PATHS = setOf("/api/v2/modpacks/upload", "/api/v2/modpacks/generate")
    }
}
