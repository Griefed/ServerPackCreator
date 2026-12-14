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
package de.griefed.serverpackcreator.app.web.integration

import com.fasterxml.jackson.databind.ObjectMapper
import de.griefed.serverpackcreator.app.web.WebService
import de.griefed.serverpackcreator.app.web.modpack.ModPack
import de.griefed.serverpackcreator.app.web.task.QueueEvent
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.Date

/**
 * The list routes against a real MongoDB, over real HTTP: a collection larger than a page is walked page by page through
 * the `Link` header, every row arriving exactly once although the rows share their date, and the walk matching
 * `X-Total-Count`; and a page or size out of range or malformed is answered 400 through the container's own error forward,
 * as a `ProblemDetail`.
 */
@ExtendWith(EmbeddedMongoAvailable::class)
@SpringBootTest(
    classes = [WebService::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "de.griefed.serverpackcreator.spring.schedules.database.cleanup=-",
        "de.griefed.serverpackcreator.spring.schedules.files.cleanup=-",
        "de.griefed.serverpackcreator.spring.schedules.reset=-",
        "de.griefed.serverpackcreator.spring.schedules.versions.refresh=-",
        EmbeddedMongoAvailable.VERSION_PROPERTY,
        EmbeddedMongoAvailable.START_TIMEOUT_PROPERTY
    ]
)
internal class ListPagingIT {

    @Autowired
    private lateinit var mongoTemplate: MongoTemplate

    @Value("\${local.server.port}")
    private var port: Int = 0

    private val http: HttpClient = HttpClient.newHttpClient()
    private val json = ObjectMapper()
    private val sameMoment = Date(1_765_000_000_000)

    @AfterEach
    fun removeWhatWasInserted() {
        mongoTemplate.remove(Query(Criteria.where("name").regex("^paging-it-")), ModPack::class.java)
        mongoTemplate.remove(Query(Criteria.where("modPackId").`is`(EVENTS_OF)), QueueEvent::class.java)
    }

    private fun get(pathAndQuery: String): HttpResponse<String> =
        http.send(HttpRequest.newBuilder(URI("http://localhost:$port$pathAndQuery")).GET().build(), HttpResponse.BodyHandlers.ofString())

    /** Follows `rel="next"` from [path]'s first page to its last, returning every row's id and the total the pages named. */
    private fun walk(path: String, size: Int): Pair<List<String>, Long> {
        val ids = mutableListOf<String>()
        var next: String? = "$path?page=0&size=$size"
        var total = -1L
        var pages = 0
        while (next != null) {
            val page = get(next)
            assertEquals(200, page.statusCode(), next)
            val rows = json.readTree(page.body())
            assertTrue(rows.isArray && rows.size() <= size, "page $next held ${rows.size()} rows")
            rows.forEach { row -> ids += row["id"].asText() }
            total = page.headers().firstValue("X-Total-Count").orElseThrow().toLong()
            next = page.headers().firstValue("Link").orElse("").split(", ")
                .firstOrNull { it.endsWith("rel=\"next\"") }?.substringAfter('<')?.substringBefore('>')
            pages++
            assertTrue(pages <= total / size + 2, "the walk did not end")
        }
        return ids to total
    }

    @Test
    fun aCollectionLargerThanAPageIsWalkedWholeAndEveryRowArrivesOnce() {
        val inserted = (0 until 250).map { index ->
            mongoTemplate.insert(ModPack().apply { name = "paging-it-$index"; dateCreated = sameMoment }).id!!
        }

        val (ids, total) = walk("/api/v2/modpacks/all", 100)

        assertEquals(total, ids.size.toLong(), "the pages held ${ids.size} rows, the total said $total")
        assertEquals(ids.size, ids.toSet().size, "a row appeared on two pages")
        assertTrue(ids.containsAll(inserted), "a row never appeared")
    }

    @Test
    fun aFilteredListIsWalkedTheSameWay() {
        repeat(250) { index ->
            mongoTemplate.insert(QueueEvent().apply { modPackId = EVENTS_OF; message = "event $index"; timestamp = sameMoment })
        }

        val (ids, total) = walk("/api/v2/events/modpack/$EVENTS_OF", 100)

        assertEquals(250L, total)
        assertEquals(250, ids.toSet().size, "a row appeared twice or never")
    }

    /** A refused page is answered 400 as a `ProblemDetail` naming what is wrong, never a 500 and never a redirect. */
    @Test
    fun aPageOrSizeOutOfRangeOrMalformedIsA400ProblemDetail() {
        for (query in listOf("size=101", "size=0", "size=-5", "size=abc", "page=-1", "page=x")) {
            val answer = get("/api/v2/modpacks/all?$query")
            assertEquals(400, answer.statusCode(), "$query answered ${answer.statusCode()}: ${answer.body()}")
            assertTrue(answer.headers().firstValue("Content-Type").orElse("").startsWith("application/problem+json"), query)
            assertEquals(400, json.readTree(answer.body())["status"].asInt(), query)
        }
        val detail = json.readTree(get("/api/v2/modpacks/all?size=101").body())["detail"].asText()
        assertTrue(detail.contains("size must be from 1 to 100"), detail)
    }

    private companion object {
        const val EVENTS_OF = "pagingitmodpack"
    }
}
