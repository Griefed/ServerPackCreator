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

import jakarta.servlet.http.HttpServletRequest
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.server.ResponseStatusException
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * How every list route pages. A route takes `page`, from 0, and `size`, from 1 to [MAX_SIZE] and [DEFAULT_SIZE_TEXT] when
 * absent, each at most once; anything else is refused with 400 before a query runs, so no request reads a collection
 * whole. It answers with the page's rows as a bare JSON array, as the routes always did, the collection's total in
 * [TOTAL_COUNT_HEADER], and the first, previous, next and last pages in an RFC 8288 [LINK_HEADER], relative to the
 * request so that it names no host. A page past the last holds no rows, and its previous page is the last.
 */
object Paging {
    /** The size of a page a request does not ask for one. */
    const val DEFAULT_SIZE_TEXT = "100"

    /** The most rows one page holds. */
    const val MAX_SIZE = 100

    /** The response header that carries the whole collection's size. */
    const val TOTAL_COUNT_HEADER = "X-Total-Count"

    /** The response header that links the neighbouring pages. */
    const val LINK_HEADER = "Link"

    private val OWN_PARAMETERS = setOf("page", "size")

    /**
     * Page [page] of [size] rows in [sort]'s order, or a 400 naming what is out of range or what [request] gave more than
     * once, which the container counts by the decoded name.
     */
    fun request(request: HttpServletRequest, page: Int, size: Int, sort: Sort): PageRequest {
        for (name in OWN_PARAMETERS) {
            if (request.getParameterValues(name).orEmpty().size > 1) {
                throw ResponseStatusException(HttpStatus.BAD_REQUEST, "$name must be given once")
            }
        }
        if (page < 0) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "page must be 0 or more, was $page")
        }
        if (size !in 1..MAX_SIZE) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "size must be from 1 to $MAX_SIZE, was $size")
        }
        return PageRequest.of(page, size, sort)
    }

    /** [page]'s rows, with the total and the links to its neighbours, relative to [request]. */
    fun <T : Any> answer(page: Page<T>, request: HttpServletRequest): ResponseEntity<List<T>> =
        answer(page, page.content, request)

    /**
     * [rows] made from [page], such as its rows counted per day, with [page]'s total and the links to its neighbours, so
     * a caller walks the same pages whatever the rows were made into.
     */
    fun <T : Any> answer(page: Page<*>, rows: List<T>, request: HttpServletRequest): ResponseEntity<List<T>> {
        val last = maxOf(page.totalPages - 1, 0)
        val links = buildList {
            add(link(request, 0, page.size, "first"))
            if (page.number > 0) {
                add(link(request, minOf(page.number - 1, last), page.size, "prev"))
            }
            if (page.number < last) {
                add(link(request, page.number + 1, page.size, "next"))
            }
            add(link(request, last, page.size, "last"))
        }
        return ResponseEntity.ok()
            .contentType(MediaType.APPLICATION_JSON)
            .header(TOTAL_COUNT_HEADER, page.totalElements.toString())
            .header(LINK_HEADER, links.joinToString(", "))
            .body(rows)
    }

    /** A link to [page] of [size], keeping the request's other parameters in their order and as they were encoded. */
    private fun link(request: HttpServletRequest, page: Int, size: Int, relation: String): String {
        val others = request.queryString.orEmpty().split('&')
            .filter { parameter -> parameter.isNotEmpty() && decodedName(parameter) !in OWN_PARAMETERS }
        val query = (listOf("page=$page", "size=$size") + others).joinToString("&")
        return "<${request.requestURI}?$query>; rel=\"$relation\""
    }

    /** [parameter]'s name as the container reads it, decoded, or as it stands when it does not decode. */
    private fun decodedName(parameter: String): String {
        val name = parameter.substringBefore('=')
        return try {
            URLDecoder.decode(name, StandardCharsets.UTF_8)
        } catch (_: IllegalArgumentException) {
            name
        }
    }
}
