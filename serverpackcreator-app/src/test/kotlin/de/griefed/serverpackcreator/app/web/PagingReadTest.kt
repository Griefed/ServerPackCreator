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

import de.griefed.serverpackcreator.app.web.modpack.ModPack
import de.griefed.serverpackcreator.app.web.modpack.ModPackService
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import org.bson.Document
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.springframework.data.domain.KeysetScrollPosition
import org.springframework.data.domain.ScrollPosition
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.MongoOperations
import org.springframework.data.mongodb.core.convert.MappingMongoConverter
import org.springframework.data.mongodb.core.convert.NoOpDbRefResolver
import org.springframework.data.mongodb.core.mapping.MongoMappingContext
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import java.util.Date

/**
 * Pins the query [Paging.read] hands its [MongoOperations] and the cursor it names from the last row, without a database;
 * [ListPagingIT] pins what a real MongoDB makes of those same queries.
 */
class PagingReadTest {

    private val converter = MappingMongoConverter(NoOpDbRefResolver.INSTANCE, MongoMappingContext())
    private val findQuery = slot<Query>()
    private val countQuery = slot<Query>()

    /** A [MongoOperations] that records the window query and the count query and answers with the given canned rows. */
    private fun operations(rows: List<ModPack>, total: Long): MongoOperations = mockk<MongoOperations>().also { operations ->
        every { operations.converter } returns converter
        every { operations.find(capture(findQuery), ModPack::class.java) } returns rows
        every { operations.count(capture(countQuery), ModPack::class.java) } returns total
    }

    private fun row(id: String, created: Date): ModPack = ModPack().also { pack ->
        assignEntityId(pack, id)
        pack.dateCreated = created
    }

    private fun cursor(created: Date, id: String): KeysetScrollPosition =
        ScrollPosition.forward(mapOf("dateCreated" to created, "id" to id)) as KeysetScrollPosition

    /** The first window asks for no criteria at all, the whole sort, and one row more than the window holds. */
    @Test
    fun firstWindowAsksForEveryRowInTheOrderOneRowLonger() {
        val first = row("a", Date(1_765_000_000_000))
        val second = row("b", Date(1_764_000_000_000))
        val result = Paging.read(operations(listOf(first, second), 42L), ModPack::class.java, null,
            Scroll(ScrollPosition.keyset(), 2, ModPackService.ORDER))

        // An unconstrained Query reports Spring's own empty marker rather than an org.bson.Document, so compare its entries.
        assertEquals(Document(), Document(findQuery.captured.queryObject))
        assertEquals(Document("dateCreated", -1).append("id", -1), findQuery.captured.sortObject)
        assertEquals(3, findQuery.captured.limit)
        assertEquals(listOf(first, second), result.content)
        assertEquals(42L, result.total)
        assertNull(result.next)
    }

    /** A descending cursor asks for rows older on the date, or the same date and an older id. */
    @Test
    fun aCursorAsksForTheRowsPastItsKeysInEachKeysOwnDirection() {
        val created = Date(1_765_000_000_000)
        Paging.read(operations(emptyList(), 0L), ModPack::class.java, null,
            Scroll(cursor(created, "b"), 2, ModPackService.ORDER))

        assertEquals(pastDescending(created, "b"), findQuery.captured.queryObject)
    }

    /** The same cursor under an ascending sort flips both comparisons to greater-than. */
    @Test
    fun anAscendingKeyAsksForTheRowsAboveIt() {
        val created = Date(1_765_000_000_000)
        val ascending = Sort.by(Sort.Direction.ASC, "dateCreated").and(Sort.by(Sort.Direction.ASC, "id"))
        Paging.read(operations(emptyList(), 0L), ModPack::class.java, null,
            Scroll(cursor(created, "b"), 2, ascending))

        assertEquals(
            Document("\$or", listOf(
                Document("dateCreated", Document("\$gt", created)),
                Document("\$and", listOf(Document("dateCreated", created), Document("id", Document("\$gt", "b"))))
            )),
            findQuery.captured.queryObject
        )
    }

    /** A filter and a cursor are both required: the window needs each, the count sees only the filter. */
    @Test
    fun aFilterAndACursorMustBothHold() {
        val created = Date(1_765_000_000_000)
        val filter = Criteria.where("status").`is`("ERROR")
        val result = Paging.read(operations(emptyList(), 5L), ModPack::class.java, filter,
            Scroll(cursor(created, "b"), 2, ModPackService.ORDER))

        assertEquals(Document("\$and", listOf(Document("status", "ERROR"), pastDescending(created, "b"))),
            findQuery.captured.queryObject)
        assertEquals(Document("status", "ERROR"), countQuery.captured.queryObject)
        assertEquals(5L, result.total)
    }

    /** A window that came back one row long drops the extra row and names the next window by the row it kept last. */
    @Test
    fun aFullWindowAndOneMoreNamesTheNextWindowByItsLastRow() {
        val first = row("a", Date(1_765_000_000_000))
        val second = row("b", Date(1_764_000_000_000))
        val third = row("c", Date(1_763_000_000_000))
        val result = Paging.read(operations(listOf(first, second, third), 9L), ModPack::class.java, null,
            Scroll(ScrollPosition.keyset(), 2, ModPackService.ORDER))

        assertEquals(listOf(first, second), result.content)
        assertEquals(mapOf("dateCreated" to second.dateCreated, "id" to checkNotNull(second.id)),
            checkNotNull(result.next).keys)
    }

    private fun pastDescending(created: Date, id: String): Document = Document("\$or", listOf(
        Document("dateCreated", Document("\$lt", created)),
        Document("\$and", listOf(Document("dateCreated", created), Document("id", Document("\$lt", id))))
    ))
}
