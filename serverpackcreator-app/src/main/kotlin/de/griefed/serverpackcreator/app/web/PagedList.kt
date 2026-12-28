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

import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.Parameters
import io.swagger.v3.oas.annotations.enums.ParameterIn
import io.swagger.v3.oas.annotations.headers.Header
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import org.springframework.http.ProblemDetail

/**
 * Declares a list route's [Paging] contract in the generated API description: its two parameters, the headers that
 * carry the total and the links, and the 400 it answers before a query runs. Only springdoc reads it.
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@Parameters(
    Parameter(
        name = "size", `in` = ParameterIn.QUERY,
        description = "Rows in the window, 1 to ${Paging.MAX_SIZE}, ${Paging.DEFAULT_SIZE_TEXT} when absent; at most once."
    ),
    Parameter(
        name = "after", `in` = ParameterIn.QUERY,
        description = "The opaque cursor the previous answer's `rel=\"next\"` link named; absent for the first window, at most once."
    )
)
@ApiResponses(
    ApiResponse(
        responseCode = "200",
        description = "One window of the list, newest first.",
        useReturnTypeSchema = true,
        headers = [
            Header(
                name = Paging.TOTAL_COUNT_HEADER,
                description = "The number of rows in the whole list.",
                schema = Schema(type = "integer", format = "int64")
            ),
            Header(
                name = Paging.LINK_HEADER,
                description = "RFC 8288 query-only links: `rel=\"first\"`, and `rel=\"next\"` while rows remain.",
                schema = Schema(type = "string")
            )
        ]
    ),
    ApiResponse(
        responseCode = "400",
        description = "A size out of range or malformed, a cursor this list did not name, a `page`, or a parameter given twice.",
        content = [Content(mediaType = "application/problem+json", schema = Schema(implementation = ProblemDetail::class))]
    )
)
annotation class PagedList
