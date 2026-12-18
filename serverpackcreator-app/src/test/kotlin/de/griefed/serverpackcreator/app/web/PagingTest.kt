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
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.http.HttpStatus
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.web.server.ResponseStatusException

/**
 * How every list route pages: what it accepts, what it refuses with 400 before a query runs, and how it describes a page,
 * a bare list with the collection's total and relative links to its neighbours.
 */
class PagingTest {
    private val order = Sort.by(Sort.Direction.DESC, "dateCreated").and(Sort.by(Sort.Direction.DESC, "id"))

    private fun request(query: String) = MockHttpServletRequest("GET", "/api/v2/modpacks/all").apply { queryString = query }

    private fun links(header: String?): Map<String, String> =
        header.orEmpty().split(", ").filter { it.isNotBlank() }.associate { link ->
            val target = link.substringAfter('<').substringBefore('>')
            link.substringAfter("rel=\"").substringBefore('"') to target
        }

    @Test
    fun aPageFromNoneTo100RowsIsAccepted() {
        assertEquals(PageRequest.of(0, 100, order), Paging.request(request(""), 0, 100, order))
        assertEquals(PageRequest.of(3, 1, order), Paging.request(request(""), 3, 1, order))
        assertEquals(PageRequest.of(0, 37, order), Paging.request(request(""), 0, 37, order))
    }

    @Test
    fun aSizeOutside1To100OrANegativePageIsRefusedWith400() {
        for ((page, size) in listOf(0 to 0, 0 to -1, 0 to 101, 0 to Int.MAX_VALUE, -1 to 10, Int.MIN_VALUE to 100)) {
            val refused = assertThrows<ResponseStatusException>("page $page, size $size") { Paging.request(request(""), page, size, order) }
            assertEquals(HttpStatus.BAD_REQUEST, refused.statusCode, "page $page, size $size")
            assertTrue(refused.reason.orEmpty().contains(if (page < 0) "page" else "size"), refused.reason)
        }
        assertTrue(
            assertThrows<ResponseStatusException> { Paging.request(request(""), 0, 101, order) }.reason.orEmpty().contains("1 to 100")
        )
    }

    /** A middle page names the total and all four neighbours, keeps the caller's other parameters, and stays relative. */
    @Test
    fun aMiddlePageNamesTheTotalAndEveryNeighbour() {
        val page = PageImpl(List(100) { "row$it" }, PageRequest.of(1, 100, order), 250)

        val answer = Paging.answer(page, request("page=1&size=100&mark=x"))

        assertEquals(page.content, answer.body)
        assertEquals("250", answer.headers.getFirst("X-Total-Count"))
        val links = links(answer.headers.getFirst("Link"))
        assertEquals(
            mapOf(
                "first" to "/api/v2/modpacks/all?page=0&size=100&mark=x",
                "prev" to "/api/v2/modpacks/all?page=0&size=100&mark=x",
                "next" to "/api/v2/modpacks/all?page=2&size=100&mark=x",
                "last" to "/api/v2/modpacks/all?page=2&size=100&mark=x"
            ),
            links
        )
    }

    @Test
    fun theFirstAndTheLastPageNameOnlyTheNeighboursTheyHave() {
        val first = links(Paging.answer(PageImpl(List(10) { it }, PageRequest.of(0, 10, order), 25), request("size=10")).headers.getFirst("Link"))
        assertEquals(setOf("first", "next", "last"), first.keys)
        assertEquals("/api/v2/modpacks/all?page=1&size=10", first["next"])

        val last = links(Paging.answer(PageImpl(List(5) { it }, PageRequest.of(2, 10, order), 25), request("page=2&size=10")).headers.getFirst("Link"))
        assertEquals(setOf("first", "prev", "last"), last.keys)
        assertEquals("/api/v2/modpacks/all?page=1&size=10", last["prev"])
    }

    /** A collection that fits one page reads as it always did: the same list, now with its total. */
    @Test
    fun aSmallCollectionIsOnePageThatIsBothFirstAndLast() {
        val answer = Paging.answer(PageImpl(listOf("a", "b"), PageRequest.of(0, 100, order), 2), request(""))

        assertEquals(listOf("a", "b"), answer.body)
        assertEquals("2", answer.headers.getFirst("X-Total-Count"))
        assertEquals(setOf("first", "last"), links(answer.headers.getFirst("Link")).keys)
    }

    /** Rows made from a page, such as its downloads counted per day, carry that page's total and links. */
    @Test
    fun rowsMadeFromAPageCarryItsTotalAndLinks() {
        val downloads = PageImpl(List(50) { it }, PageRequest.of(2, 100, order), 250)

        val answer = Paging.answer(downloads, listOf("3 on one day"), request("page=2"))

        assertEquals(listOf("3 on one day"), answer.body)
        assertEquals("250", answer.headers.getFirst("X-Total-Count"))
        assertEquals(setOf("first", "prev", "last"), links(answer.headers.getFirst("Link")).keys)
    }

    @Test
    fun anEmptyCollectionHasATotalOfNoneAndOnePage() {
        val answer = Paging.answer(PageImpl(emptyList<String>(), PageRequest.of(0, 100, order), 0), request(""))

        assertEquals(emptyList<String>(), answer.body)
        assertEquals("0", answer.headers.getFirst("X-Total-Count"))
        assertEquals("/api/v2/modpacks/all?page=0&size=100", links(answer.headers.getFirst("Link"))["last"])
        assertNull(links(answer.headers.getFirst("Link"))["next"])
    }

    /** A page or size given more than once, however its name was encoded, is ambiguous, so it is refused with 400. */
    @Test
    fun aPageOrSizeGivenTwiceIsRefusedWith400() {
        for (name in listOf("page", "size")) {
            val twice = request("").apply { addParameter(name, "1", "2") }

            val refused = assertThrows<ResponseStatusException>(name) { Paging.request(twice, 1, 10, order) }

            assertEquals(HttpStatus.BAD_REQUEST, refused.statusCode, name)
            assertTrue(refused.reason.orEmpty().contains("$name must be given once"), refused.reason)
        }
    }

    /** A page past the last holds no rows, and its previous page is the last one, from where the caller can walk back. */
    @Test
    fun aPagePastTheLastHoldsNoRowsAndLinksBackToTheLastPage() {
        val answer = Paging.answer(PageImpl(emptyList<String>(), PageRequest.of(5, 10, order), 25), request("page=5&size=10"))

        assertEquals(HttpStatus.OK, answer.statusCode)
        assertEquals(emptyList<String>(), answer.body)
        val links = links(answer.headers.getFirst("Link"))
        assertEquals(setOf("first", "prev", "last"), links.keys)
        assertEquals("/api/v2/modpacks/all?page=2&size=10", links["prev"])
    }

    /** A link names its page and size once, whichever way the request spelled their names. */
    @Test
    fun aLinkNeverRepeatsAPageOrSizeHoweverItWasEncoded() {
        val answer = Paging.answer(
            PageImpl(List(10) { it }, PageRequest.of(1, 10, order), 35),
            request("%70age=1&mark=x&%73ize=10&odd=%zz")
        )

        assertEquals("/api/v2/modpacks/all?page=2&size=10&mark=x&odd=%zz", links(answer.headers.getFirst("Link"))["next"])
    }

    /** The links name the path the request came through, the servlet context path included. */
    @Test
    fun aLinkKeepsTheContextPathTheRequestCameThrough() {
        val throughAContextPath = MockHttpServletRequest("GET", "/spc/api/v2/modpacks/all").apply {
            contextPath = "/spc"
            queryString = "page=0"
        }

        val links = links(Paging.answer(PageImpl(List(10) { it }, PageRequest.of(0, 10, order), 25), throughAContextPath).headers.getFirst("Link"))

        assertEquals("/spc/api/v2/modpacks/all?page=1&size=10", links["next"])
    }
}
