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
import org.springframework.data.domain.KeysetScrollPosition
import org.springframework.data.domain.ScrollPosition
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.MongoOperations
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.server.ResponseStatusException
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Date

/**
 * How every list route pages: by key, so a row added or deleted while a caller walks the list moves no other row past
 * it. A route takes `size`, from 1 to [MAX_SIZE] and [DEFAULT_SIZE_TEXT] when absent, and `after`, the opaque cursor its
 * previous answer named, each at most once; `page`, a malformed or foreign cursor, or anything out of range is refused
 * with 400 before a query runs. It answers with the rows as a bare JSON array, the list's total in
 * [TOTAL_COUNT_HEADER], and in an RFC 8288 [LINK_HEADER] its first window and, while rows remain, the next one. The links
 * are query-only references, which a client resolves against the URL it asked, so they hold behind a proxy that strips a
 * path prefix.
 */
object Paging {
    /** The size of a window a request does not ask for one. */
    const val DEFAULT_SIZE_TEXT = "100"

    /** The most rows one window holds. */
    const val MAX_SIZE = 100

    /** The response header that carries the whole list's size. */
    const val TOTAL_COUNT_HEADER = "X-Total-Count"

    /** The response header that links the first and the next window. */
    const val LINK_HEADER = "Link"

    private const val AFTER = "after"
    private const val SIZE = "size"
    private const val PAGE = "page"
    private val OWN_PARAMETERS = setOf(AFTER, SIZE, PAGE)
    private val LINK_DELIMITERS = setOf(',', ';', '<', '>', '"')

    /**
     * The window of [size] rows in [sort]'s order that follows the cursor [after], or the first window when it is absent,
     * or a 400 naming what [request] gave wrongly or more than once, which the container counts by the decoded name.
     */
    fun request(request: HttpServletRequest, after: String?, size: Int, sort: Sort): Scroll {
        if (request.getParameterValues(PAGE) != null) {
            throw ResponseStatusException(
                HttpStatus.BAD_REQUEST, "page is not accepted: follow the Link header's next, which names the cursor"
            )
        }
        for (name in listOf(AFTER, SIZE)) {
            if (request.getParameterValues(name).orEmpty().size > 1) {
                throw ResponseStatusException(HttpStatus.BAD_REQUEST, "$name must be given once")
            }
        }
        if (size !in 1..MAX_SIZE) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "size must be from 1 to $MAX_SIZE, was $size")
        }
        val cursor = after
        val position = if (cursor == null) {
            ScrollPosition.keyset()
        } else {
            ScrollPosition.forward(Cursor.decode(cursor, sort.map { order -> order.property }.toSet()))
        }
        return Scroll(position, size, sort)
    }

    /**
     * The window [scroll] names of the [type] documents [filter] matches, or of all of them, with their total. The window
     * is the rows past the cursor's keys in the sort's own directions, read one row long to learn whether another follows.
     * Spring Data's keyset scrolling is not used because it forces the id ascending, which no list's order is.
     */
    fun <T : Any> read(operations: MongoOperations, type: Class<T>, filter: Criteria?, scroll: Scroll): Rows<T> {
        val past = scroll.position.keys.takeIf { it.isNotEmpty() }?.let { keys -> pastKeys(scroll.sort, keys) }
        val window = listOfNotNull(filter, past).let { parts ->
            when (parts.size) {
                0 -> Query()
                1 -> Query(parts.single())
                else -> Query(Criteria().andOperator(parts))
            }
        }
        val read = operations.find(window.with(scroll.sort).limit(scroll.size + 1), type)
        val content = read.take(scroll.size)
        val next = if (read.size > scroll.size) ScrollPosition.forward(keysOf(operations, type, content.last(), scroll.sort)) else null
        return Rows(content, operations.count(filter?.let { Query(it) } ?: Query(), type), scroll, next)
    }

    /** The rows that sort after [keys]: for each sort key, equal on every key before it and past it in its direction. */
    private fun pastKeys(sort: Sort, keys: Map<String, Any>): Criteria {
        val orders = sort.toList()
        val branches = orders.indices.map { index ->
            val order = orders[index]
            val key = keys.getValue(order.property)
            val beyond = Criteria.where(order.property).let { if (order.isDescending) it.lt(key) else it.gt(key) }
            val equal = orders.take(index).map { before -> Criteria.where(before.property).`is`(keys.getValue(before.property)) }
            if (equal.isEmpty()) beyond else Criteria().andOperator(equal + beyond)
        }
        return Criteria().orOperator(branches)
    }

    /** [row]'s values of [sort]'s keys. An id stays the string the entity holds; the query mapper stores it as an ObjectId. */
    private fun <T : Any> keysOf(operations: MongoOperations, type: Class<T>, row: T, sort: Sort): Map<String, Any> {
        val entity = operations.converter.mappingContext.getRequiredPersistentEntity(type)
        val accessor = entity.getPropertyAccessor(row)
        return sort.associate { order ->
            val property = entity.getRequiredPersistentProperty(order.property)
            val value = checkNotNull(accessor.getProperty(property)) { "${type.simpleName}.${order.property} is a sort key and was null" }
            order.property to value
        }
    }

    /** [rows] with their total and the links to the first and the next window, relative to [request]. */
    fun <T : Any> answer(rows: Rows<T>, request: HttpServletRequest): ResponseEntity<List<T>> =
        answer(rows, rows.content, request)

    /**
     * [made] from [rows], such as its downloads counted per day, with [rows]' total and links, so a caller walks the same
     * windows whatever the rows were made into.
     */
    fun <T : Any> answer(rows: Rows<*>, made: List<T>, request: HttpServletRequest): ResponseEntity<List<T>> {
        val links = buildList {
            add(link(request, null, rows.scroll.size, "first"))
            rows.next?.let { next -> add(link(request, Cursor.encode(next.keys), rows.scroll.size, "next")) }
        }
        return ResponseEntity.ok()
            .contentType(MediaType.APPLICATION_JSON)
            .header(TOTAL_COUNT_HEADER, rows.total.toString())
            .header(LINK_HEADER, links.joinToString(", "))
            .body(made)
    }

    /** A query-only link to the window after [cursor], keeping the request's other parameters as they were encoded. */
    private fun link(request: HttpServletRequest, cursor: String?, size: Int, relation: String): String {
        val others = request.queryString.orEmpty().split('&')
            .filter { parameter -> parameter.isNotEmpty() && decodedName(parameter) !in OWN_PARAMETERS }
            .map(::linkSafe)
        val own = listOfNotNull(cursor?.let { "$AFTER=${URLEncoder.encode(it, StandardCharsets.UTF_8)}" }, "$SIZE=$size")
        return "<?${(own + others).joinToString("&")}>; rel=\"$relation\""
    }

    /**
     * [parameter] with each character that would end or split a Link header's URI reference percent-encoded: the
     * delimiters `, ; < > "`, space and the other ASCII controls. What the client already encoded stays as it is.
     */
    private fun linkSafe(parameter: String): String = buildString {
        for (character in parameter) {
            val delimits = character.code <= 0x20 || character in LINK_DELIMITERS
            append(if (delimits) "%%%02X".format(character.code) else character.toString())
        }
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

    /**
     * The `after` cursor: the sort keys of a window's last row, each named and typed, in URL-safe Base64. It is opaque to
     * callers, and a route accepts only one that names exactly its own sort keys.
     */
    internal object Cursor {
        private val encoder = Base64.getUrlEncoder().withoutPadding()
        private val decoder = Base64.getUrlDecoder()

        /** [keys] as a cursor; a key of a type no list sorts by is a programming error. */
        fun encode(keys: Map<String, Any?>): String = encoder.encodeToString(
            keys.entries.joinToString("\n") { (name, value) ->
                val typed = when (value) {
                    is Date -> "d${value.time}"
                    is String -> "s$value"
                    is Long -> "l$value"
                    is Int -> "l$value"
                    else -> throw IllegalStateException("A list sorts by $name, whose ${value?.javaClass} no cursor holds")
                }
                "$name=${encoder.encodeToString(typed.toByteArray(StandardCharsets.UTF_8))}"
            }.toByteArray(StandardCharsets.UTF_8)
        )

        /** The keys [cursor] names, or a 400 when it is not a cursor naming exactly [expected]. */
        fun decode(cursor: String, expected: Set<String>): Map<String, Any> {
            val keys = try {
                String(decoder.decode(cursor), StandardCharsets.UTF_8).split('\n').associate { entry ->
                    val name = entry.substringBefore('=', "")
                    val typed = String(decoder.decode(entry.substringAfter('=')), StandardCharsets.UTF_8)
                    val value: Any = when (typed.firstOrNull()) {
                        'd' -> Date(typed.substring(1).toLong())
                        's' -> typed.substring(1)
                        'l' -> typed.substring(1).toLong()
                        else -> throw IllegalArgumentException("unknown key type")
                    }
                    name to value
                }
            } catch (_: IllegalArgumentException) {
                null
            }
            if (keys == null || keys.keys != expected) {
                throw ResponseStatusException(HttpStatus.BAD_REQUEST, "after is not a cursor this list named")
            }
            return keys
        }
    }
}

/** The window a list route reads: the [size] rows after [position], in [sort]'s order. */
data class Scroll(val position: KeysetScrollPosition, val size: Int, val sort: Sort)

/** One window of a list: its rows, the whole list's [total], the [scroll] that read it, and where the next window starts, or null at the end. */
data class Rows<T>(val content: List<T>, val total: Long, val scroll: Scroll, val next: KeysetScrollPosition?)
