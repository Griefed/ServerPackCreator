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

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.data.domain.ScrollPosition
import org.springframework.data.domain.Sort
import org.springframework.http.HttpStatus
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.web.server.ResponseStatusException
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Date

/**
 * How every list route pages: what it accepts, what it refuses with 400 before a query runs, and how it describes a
 * window, a bare list with the list's total and query-only links to the first and the next window.
 */
class PagingTest {
    private val order = Sort.by(Sort.Direction.DESC, "dateCreated").and(Sort.by(Sort.Direction.DESC, "id"))
    private val lastRow = mapOf<String, Any>("dateCreated" to Date(1_765_000_000_123), "id" to "6b268e0682d7bb68b99ca470")

    /** A request for [query], its parameters parsed as the container parses them. */
    private fun request(query: String) = MockHttpServletRequest("GET", "/api/v2/modpacks/all").apply {
        queryString = query
        query.split('&').filter { it.isNotEmpty() }.forEach { parameter ->
            val name = runCatching { URLDecoder.decode(parameter.substringBefore('='), StandardCharsets.UTF_8) }
                .getOrDefault(parameter.substringBefore('='))
            addParameter(name, parameter.substringAfter('=', ""))
        }
    }

    /** The header's links by relation, read as RFC 8288 writes them rather than split on every comma. */
    private fun links(header: String?): Map<String, String> =
        Regex("<([^>]*)>\\s*;\\s*rel=\"?([^\",;]*)\"?").findAll(header.orEmpty())
            .associate { match -> match.groupValues[2] to match.groupValues[1] }

    private fun refusal(query: String, after: String? = null, size: Int = 100): ResponseStatusException =
        assertThrows<ResponseStatusException>(query) { Paging.request(request(query), after, size, order) }
            .also { assertEquals(HttpStatus.BAD_REQUEST, it.statusCode, query) }

    @Test
    fun aRequestWithoutACursorAsksForTheFirstWindowOfItsSize() {
        assertEquals(Scroll(ScrollPosition.keyset(), 100, order), Paging.request(request(""), null, 100, order))
        assertEquals(Scroll(ScrollPosition.keyset(), 1, order), Paging.request(request("size=1"), null, 1, order))
    }

    @Test
    fun aSizeOutside1To100IsRefusedWith400() {
        for (size in listOf(0, -1, 101, Int.MAX_VALUE, Int.MIN_VALUE)) {
            assertTrue(refusal("size=$size", size = size).reason.orEmpty().contains("1 to 100"), "size $size")
        }
    }

    /** A page number belongs to a scheme the lists no longer use, so it is refused rather than silently ignored. */
    @Test
    fun aPageNumberIsRefusedWith400() {
        for (query in listOf("page=0", "page=3&size=10", "%70age=1")) {
            assertTrue(refusal(query).reason.orEmpty().contains("page is not accepted"), query)
        }
    }

    /** A cursor or size given more than once, however its name was encoded, is ambiguous, so it is refused with 400. */
    @Test
    fun aCursorOrSizeGivenTwiceIsRefusedWith400() {
        val cursor = Paging.Cursor.encode(lastRow)
        for ((name, query) in listOf("size" to "size=1&%73ize=2", "after" to "after=$cursor&after=$cursor")) {
            assertTrue(refusal(query, after = cursor).reason.orEmpty().contains("$name must be given once"), query)
        }
    }

    /** The window after a cursor starts past the keys it names, typed as they were stored. */
    @Test
    fun aCursorReachesTheQueryAsTheKeysItNamed() {
        val cursor = Paging.Cursor.encode(lastRow)

        val scroll = Paging.request(request("after=$cursor&size=10"), cursor, 10, order)

        assertEquals(Scroll(ScrollPosition.forward(lastRow), 10, order), scroll)
    }

    /** A cursor that does not decode, holds a key of no known type, or names keys other than the list's sort is refused. */
    @Test
    fun aCursorThisListDidNotNameIsRefusedWith400() {
        val encoder = Base64.getUrlEncoder().withoutPadding()
        fun raw(text: String) = encoder.encodeToString(text.toByteArray(StandardCharsets.UTF_8))
        for (cursor in listOf(
            "", "not-a-cursor", "%%%", raw("dateCreated=${raw("x1")}\nid=${raw("s6b268e0682d7bb68b99ca470")}"),
            raw("dateCreated=${raw("dnope")}\nid=${raw("s6b268e0682d7bb68b99ca470")}"),
            Paging.Cursor.encode(mapOf("timestamp" to Date(0), "id" to "6b268e0682d7bb68b99ca471")),
            Paging.Cursor.encode(mapOf("id" to "6b268e0682d7bb68b99ca471"))
        )) {
            assertTrue(refusal("after=$cursor", after = cursor).reason.orEmpty().contains("after is not a cursor"), cursor)
        }
    }

    /** A window with rows past it names the total and links the first window and the next, both query-only. */
    @Test
    fun aWindowWithMoreRowsLinksTheFirstAndTheNextWindow() {
        val scroll = Scroll(ScrollPosition.keyset(), 10, order)

        val answer = Paging.answer(Rows(List(10) { it }, 35, scroll, ScrollPosition.forward(lastRow)), request("size=10&mark=x"))

        assertEquals(HttpStatus.OK, answer.statusCode)
        assertEquals(List(10) { it }, answer.body)
        assertEquals("35", answer.headers.getFirst("X-Total-Count"))
        val links = links(answer.headers.getFirst("Link"))
        assertEquals("?size=10&mark=x", links["first"])
        assertEquals("?after=${Paging.Cursor.encode(lastRow)}&size=10&mark=x", links["next"])
    }

    /** The last window links only the first: there is no next, and a walk ends where the link does. */
    @Test
    fun theLastWindowLinksOnlyTheFirst() {
        val answer = Paging.answer(Rows(List(5) { it }, 5, Scroll(ScrollPosition.keyset(), 10, order), null), request(""))

        assertEquals(setOf("first"), links(answer.headers.getFirst("Link")).keys)
        assertEquals("5", answer.headers.getFirst("X-Total-Count"))
    }

    /** An empty list is one empty window with a total of none. */
    @Test
    fun anEmptyListIsOneEmptyWindow() {
        val answer = Paging.answer(Rows(emptyList<String>(), 0, Scroll(ScrollPosition.keyset(), 100, order), null), request(""))

        assertEquals(emptyList<String>(), answer.body)
        assertEquals("0", answer.headers.getFirst("X-Total-Count"))
        assertEquals(mapOf("first" to "?size=100"), links(answer.headers.getFirst("Link")))
    }

    /** Rows made from a window, such as its downloads counted per day, carry the window's total and links. */
    @Test
    fun rowsMadeFromAWindowCarryItsTotalAndLinks() {
        val rows = Rows(List(10) { it }, 25, Scroll(ScrollPosition.keyset(), 10, order), ScrollPosition.forward(lastRow))

        val answer = Paging.answer(rows, listOf("made"), request("size=10"))

        assertEquals(listOf("made"), answer.body)
        assertEquals("25", answer.headers.getFirst("X-Total-Count"))
        assertTrue(links(answer.headers.getFirst("Link")).getValue("next").startsWith("?after="))
    }

    /** A link names its cursor and size once, whichever way the request spelled their names, and keeps every other parameter. */
    @Test
    fun aLinkNeverRepeatsACursorOrSizeHoweverItWasEncoded() {
        val rows = Rows(List(10) { it }, 35, Scroll(ScrollPosition.keyset(), 10, order), ScrollPosition.forward(lastRow))

        val next = links(Paging.answer(rows, request("%61fter=old&mark=x&%73ize=10&odd=%zz")).headers.getFirst("Link"))["next"]

        assertEquals("?after=${Paging.Cursor.encode(lastRow)}&size=10&mark=x&odd=%zz", next)
    }

    /** A parameter copied into a link cannot split the header or end the link, however raw the client sent it. */
    @Test
    fun aCopiedParameterCannotSplitTheLinkHeader() {
        val rows = Rows(List(10) { it }, 35, Scroll(ScrollPosition.keyset(), 10, order), ScrollPosition.forward(lastRow))

        val header = Paging.answer(rows, request("mark=a,b;c<d>\"e f&size=10")).headers.getFirst("Link").orEmpty()

        assertEquals(
            "?after=${Paging.Cursor.encode(lastRow)}&size=10&mark=a%2Cb%3Bc%3Cd%3E%22e%20f",
            links(header)["next"]
        )
        assertEquals(2, links(header).size, header)
    }

    /**
     * The links are query-only, so they resolve against whatever URL the caller asked, the servlet context path or a
     * proxy's prefix included, and never name a path the server only believes it serves.
     */
    @Test
    fun aLinkNamesNoPath() {
        val throughAContextPath = MockHttpServletRequest("GET", "/spc/api/v2/modpacks/all").apply { contextPath = "/spc" }
        val rows = Rows(List(10) { it }, 25, Scroll(ScrollPosition.keyset(), 10, order), ScrollPosition.forward(lastRow))

        val header = Paging.answer(rows, throughAContextPath).headers.getFirst("Link").orEmpty()

        assertFalse(header.contains("/"), header)
        assertTrue(links(header).values.all { it.startsWith("?") }, header)
    }

    /** A cursor survives its own round trip with every key type a list sorts by, so the next window starts where this ended. */
    @Test
    fun aCursorDecodesToTheKeysItWasMadeFrom() {
        val keys = mapOf<String, Any>("downloadedAt" to Date(42), "id" to "6b268e0682d7bb68b99ca470", "name" to "a=b\nc")

        assertEquals(keys, Paging.Cursor.decode(Paging.Cursor.encode(keys), keys.keys))
    }
}
