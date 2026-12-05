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
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType

/**
 * What the servlet filters that refuse a request before its body is read share: the path a request is routed by, and a
 * refusal the filter writes itself. Never `sendError`, whose forward to `/error` would replace the body with
 * `ErrorRedirect`'s `ProblemDetail`.
 */
object EarlyRefusal {

    /**
     * The path [request] is routed by. The container's servlet path is decoded, normalised and free of path parameters;
     * it is empty only where nothing mapped the request yet, and then the raw URI stands in.
     */
    fun pathOf(request: HttpServletRequest): String {
        val mapped = request.servletPath + (request.pathInfo ?: "")
        if (mapped.isNotEmpty()) {
            return mapped
        }
        return request.requestURI.removePrefix(request.contextPath).substringBefore(';')
    }

    /** Answers with [status], a `Retry-After` of [retryAfterSeconds] and [body] as JSON. */
    fun write(
        response: HttpServletResponse,
        objectMapper: ObjectMapper,
        status: HttpStatus,
        retryAfterSeconds: Long,
        body: Any
    ) {
        response.status = status.value()
        response.setHeader(HttpHeaders.RETRY_AFTER, retryAfterSeconds.toString())
        response.contentType = MediaType.APPLICATION_JSON_VALUE
        response.characterEncoding = Charsets.UTF_8.name()
        objectMapper.writeValue(response.outputStream, body)
    }
}
