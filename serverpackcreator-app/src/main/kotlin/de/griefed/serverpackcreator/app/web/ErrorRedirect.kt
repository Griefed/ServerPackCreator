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

import jakarta.servlet.RequestDispatcher
import jakarta.servlet.http.HttpServletRequest
import org.springframework.boot.autoconfigure.web.ErrorProperties.IncludeAttribute
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.web.error.ErrorAttributeOptions
import org.springframework.boot.web.error.ErrorAttributeOptions.Include
import org.springframework.boot.webmvc.error.ErrorAttributes
import org.springframework.boot.webmvc.error.ErrorController
import org.springframework.core.env.Environment
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.context.request.ServletWebRequest
import java.net.URI

/**
 * Answers every request the servlet container forwards to `/error`.
 *
 * A page URL is redirected to the SPA's `/#/error` page. A failed `/api/` request keeps its own status and gets a
 * `ProblemDetail` body instead: the redirect would end in `index.html` with a 200, which a JSON client takes for a
 * successful response. The body's `detail` is the error's message when `spring.web.error.include-message` allows it,
 * as it would be in Spring Boot's own error responses; a stack trace never is.
 *
 * @author Griefed
 */
@Suppress("unused")
@RestController
class ErrorRedirect(
    private val errorAttributes: ErrorAttributes,
    environment: Environment
) : ErrorController {

    /** Whether a failed API request's `ProblemDetail` carries the error's message, as [INCLUDE_MESSAGE_KEY] says. */
    private val includeMessage: IncludeAttribute = Binder.get(environment)
        .bind(INCLUDE_MESSAGE_KEY, IncludeAttribute::class.java)
        .orElse(null) ?: IncludeAttribute.NEVER

    @RequestMapping(value = ["/error"])
    fun error(request: HttpServletRequest): ResponseEntity<*> {
        val originalUri = request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI) as? String ?: ""
        if (originalUri.startsWith(request.contextPath + API_PREFIX)) {
            val status = HttpStatus.resolve(request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE) as? Int ?: 500)
                ?: HttpStatus.INTERNAL_SERVER_ERROR
            val problem = ProblemDetail.forStatus(status)
            problem.instance = URI.create(originalUri)
            messageOf(request)?.let { message -> problem.detail = message }
            return ResponseEntity.status(status).body(problem)
        }
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(request.contextPath + "/#/error")).build<Any>()
    }

    /** The error's message as Spring Boot's own error attributes read it, when [includeMessage] lets it out. */
    private fun messageOf(request: HttpServletRequest): String? {
        val included = when (includeMessage) {
            IncludeAttribute.ALWAYS -> true
            IncludeAttribute.ON_PARAM -> request.getParameter("message")?.let { !it.equals("false", ignoreCase = true) } ?: false
            IncludeAttribute.NEVER -> false
        }
        if (!included) {
            return null
        }
        val attributes = errorAttributes.getErrorAttributes(ServletWebRequest(request), ErrorAttributeOptions.of(Include.MESSAGE))
        return attributes["message"] as? String
    }

    private companion object {
        const val API_PREFIX = "/api/"

        /** Spring Boot's property deciding whether an error response carries the error's message. */
        const val INCLUDE_MESSAGE_KEY = "spring.web.error.include-message"
    }
}
