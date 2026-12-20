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
import de.griefed.serverpackcreator.app.web.modpack.ModPackDownload
import de.griefed.serverpackcreator.app.web.modpack.ModPackStatus
import de.griefed.serverpackcreator.app.web.serverpack.ServerPack
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackDownload
import de.griefed.serverpackcreator.app.web.serverpack.customizing.RunConfiguration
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
import org.springframework.data.mongodb.core.query.Update
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.Date

/**
 * The list routes against a real MongoDB, over real HTTP: a collection larger than a page is walked page by page through
 * the `Link` header, every row arriving exactly once although the rows share their date, and the walk matching
 * `X-Total-Count`; every controller with a list route exposes both headers to a page served from elsewhere; and a page
 * or size out of range or malformed is answered 400 through the container's own error forward, as a `ProblemDetail`.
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
        mongoTemplate.remove(Query(Criteria.where("modpackId").`is`(SERVER_PACKS_OF)), ServerPack::class.java)
        mongoTemplate.remove(Query(Criteria.where("minecraftVersion").`is`(RUN_CONFIGS_FOR)), RunConfiguration::class.java)
        mongoTemplate.remove(Query(Criteria.where("downloadedAt").`is`(sameMoment)), ModPackDownload::class.java)
        mongoTemplate.remove(Query(Criteria.where("downloadedAt").`is`(sameMoment)), ServerPackDownload::class.java)
    }

    /** The [id] MongoDB assigned a document it stored, which it always does. */
    private fun storedId(id: String?): String = requireNotNull(id) { "MongoDB stored a document without assigning an id" }

    private fun get(pathAndQuery: String): HttpResponse<String> =
        http.send(
            HttpRequest.newBuilder(URI("http://localhost:$port$pathAndQuery")).timeout(Duration.ofSeconds(30)).GET().build(),
            HttpResponse.BodyHandlers.ofString()
        )

    /** [pathAndQuery] asked by a page served from another site, as its `Origin` header says. */
    private fun getAcrossSites(pathAndQuery: String): HttpResponse<String> = http.send(
        HttpRequest.newBuilder(URI("http://localhost:$port$pathAndQuery"))
            .timeout(Duration.ofSeconds(30))
            .header("Origin", "http://elsewhere.example").GET().build(),
        HttpResponse.BodyHandlers.ofString()
    )

    /**
     * Asserts that walking [path] yields every row of the collection once, [inserted] among them in the list's order:
     * newest first, which for rows of one moment, or a list ordered by id alone, is their ids from the highest down, the
     * reverse of the order they were inserted in.
     */
    private fun assertWalkedWhole(path: String, inserted: List<String>) {
        val (ids, total) = walk(path, 100)
        assertEquals(total, ids.size.toLong(), "$path: the pages held ${ids.size} rows, the total said $total")
        assertEquals(ids.size, ids.toSet().size, "$path: a row appeared on two pages")
        assertTrue(ids.containsAll(inserted), "$path: a row never appeared")
        val insertedSet = inserted.toSet()
        assertEquals(inserted.reversed(), ids.filter { it in insertedSet }, "$path: rows not in the list's order")
    }

    /**
     * Walks [path] and, once its first page is read, deletes one row that page held with [remove], as the nightly cleanup
     * deletes one; asserts every row of [inserted] still stored when the walk ends was read.
     */
    private fun assertDeletionDuringAWalkLeavesNoRowUnread(
        path: String,
        inserted: List<String>,
        remove: (String) -> Unit
    ) {
        var deleted: String? = null
        val (ids, _) = walk(path, 100) { pages, readSoFar ->
            if (pages == 1) {
                deleted = inserted.first { it in readSoFar }
                    .also(remove)
            }
        }
        val unread = inserted.filter { it != deleted && it !in ids }
        assertEquals(emptyList<String>(), unread, "$path: rows still stored that the walk never read")
    }

    /**
     * Follows `rel="next"` from [path]'s first page to its last, returning every row's id and the total the pages named.
     * Each link is resolved against the page that named it, as RFC 3986 and a browser resolve one; `java.net.URI.resolve`
     * follows RFC 2396 instead, which drops the last path segment for a query-only reference. [afterEachPage] runs once a page has
     * been read, with the number of pages and the ids read so far.
     */
    private fun walk(path: String, size: Int, afterEachPage: (Int, List<String>) -> Unit = { _, _ -> }): Pair<List<String>, Long> {
        val ids = mutableListOf<String>()
        var next: String? = "$path?size=$size"
        var total = -1L
        var pages = 0
        while (next != null) {
            val page = get(next)
            assertEquals(200, page.statusCode(), next)
            val rows = json.readTree(page.body())
            assertTrue(rows.isArray && rows.size() <= size, "page $next held ${rows.size()} rows")
            rows.forEach { row -> ids += row["id"].asText() }
            total = page.headers().firstValue("X-Total-Count").orElseThrow().toLong()
            val target = NEXT_LINK.find(page.headers().firstValue("Link").orElse(""))?.groupValues?.get(1)
            val asked = next
            next = target?.let { reference ->
                assertTrue(reference.startsWith("?"), "a link that is not query-only: $reference")
                asked.substringBefore('?') + reference
            }
            pages++
            assertTrue(pages <= total / size + 2, "the walk did not end")
            afterEachPage(pages, ids)
        }
        return ids to total
    }

    @Test
    fun aCollectionLargerThanAPageIsWalkedWholeAndEveryRowArrivesOnce() {
        val inserted = (0 until 250).map { index ->
            storedId(mongoTemplate.insert(ModPack().apply { name = "paging-it-$index"; dateCreated = sameMoment }).id)
        }

        assertWalkedWhole("/api/v2/modpacks/all", inserted)
    }

    /**
     * A row deleted from a page the walk has already read, as the nightly cleanup deletes one, takes no unread row with it:
     * every row still stored when the walk ends was read.
     */
    @Test
    fun aRowDeletedFromAPageAlreadyReadLeavesNoRowUnread() {
        val inserted = (0 until 250).map { index ->
            storedId(mongoTemplate.insert(ModPack().apply { name = "paging-it-$index"; dateCreated = sameMoment }).id)
        }

        assertDeletionDuringAWalkLeavesNoRowUnread("/api/v2/modpacks/all", inserted) { id ->
            mongoTemplate.remove(Query(Criteria.where("id").`is`(id)), ModPack::class.java)
        }
    }

    /** Every other list keeps the same promise: a row deleted from a page already read takes no unread row with it. */
    @Test
    fun aRowDeletedDuringAWalkOfAnyOtherListLeavesNoRowUnread() {
        val serverPacks = (0 until 250).map {
            storedId(
                mongoTemplate.insert(
                    ServerPack(0, null, null, null, null, SERVER_PACKS_OF).apply { dateCreated = sameMoment }
                ).id
            )
        }
        val runConfigurations = (0 until 250).map {
            storedId(
                mongoTemplate.insert(
                    RunConfiguration(RUN_CONFIGS_FOR, "Forge", "47.2.0", mutableListOf(), mutableListOf(), mutableListOf())
                ).id
            )
        }
        val events = (0 until 250).map { index ->
            storedId(
                mongoTemplate.insert(
                    QueueEvent().apply { modPackId = EVENTS_OF; message = "event $index"; timestamp = sameMoment }
                ).id
            )
        }

        assertDeletionDuringAWalkLeavesNoRowUnread("/api/v2/serverpacks/all", serverPacks) { id ->
            mongoTemplate.remove(Query(Criteria.where("id").`is`(id)), ServerPack::class.java)
        }
        assertDeletionDuringAWalkLeavesNoRowUnread("/api/v2/runconfigs/all", runConfigurations) { id ->
            mongoTemplate.remove(Query(Criteria.where("id").`is`(id)), RunConfiguration::class.java)
        }
        assertDeletionDuringAWalkLeavesNoRowUnread("/api/v2/events/all", events) { id ->
            mongoTemplate.remove(Query(Criteria.where("id").`is`(id)), QueueEvent::class.java)
        }
    }

    @Test
    fun serverPacksAndRunConfigurationsAreWalkedTheSameWay() {
        val serverPacks = (0 until 250).map {
            storedId(mongoTemplate.insert(ServerPack(0, null, null, null, null, SERVER_PACKS_OF).apply { dateCreated = sameMoment }).id)
        }
        val runConfigurations = (0 until 250).map {
            storedId(mongoTemplate.insert(RunConfiguration(RUN_CONFIGS_FOR, "Forge", "47.2.0", mutableListOf(), mutableListOf(), mutableListOf())).id)
        }

        assertWalkedWhole("/api/v2/serverpacks/all", serverPacks)
        assertWalkedWhole("/api/v2/runconfigs/all", runConfigurations)
    }

    /**
     * A pack's download history is a query on a `@DBRef`, and its downloads of one moment are told apart by their id alone,
     * so a walk of it must still yield each download once. The whole history is walked as well.
     */
    @Test
    fun theDownloadHistoriesAreWalkedTheSameWay() {
        val modPack = mongoTemplate.insert(ModPack().apply { name = "paging-it-downloaded" })
        val serverPack = mongoTemplate.insert(ServerPack(0, null, null, null, null, SERVER_PACKS_OF))
        val modPackDownloads = (0 until 250).map { storedId(mongoTemplate.insert(ModPackDownload(modPack)).id) }
        val serverPackDownloads = (0 until 250).map { storedId(mongoTemplate.insert(ServerPackDownload(serverPack)).id) }
        val atTheSameMoment = Update().set("downloadedAt", sameMoment)
        mongoTemplate.updateMulti(Query(Criteria.where("id").`in`(modPackDownloads)), atTheSameMoment, ModPackDownload::class.java)
        mongoTemplate.updateMulti(Query(Criteria.where("id").`in`(serverPackDownloads)), atTheSameMoment, ServerPackDownload::class.java)

        for ((path, inserted) in listOf(
            "/api/v2/stats/downloads/modpacks/${modPack.id}" to modPackDownloads,
            "/api/v2/stats/downloads/serverpacks/${serverPack.id}" to serverPackDownloads
        )) {
            val (ids, total) = walk(path, 100)
            assertEquals(250L, total, path)
            assertEquals(250, ids.size, "$path: a row appeared twice")
            assertEquals(inserted.toSet(), ids.toSet(), path)
        }
        assertWalkedWhole("/api/v2/stats/downloads/modpacks/history", modPackDownloads)
        assertWalkedWhole("/api/v2/stats/downloads/serverpacks/history", serverPackDownloads)
    }

    /**
     * A browser hides from a page served elsewhere every header the answer does not name in
     * `Access-Control-Expose-Headers`, so each controller with a list route names both paging headers.
     */
    @Test
    fun everyListRouteExposesItsPagingHeadersAcrossSites() {
        for (path in listOf(
            "/api/v2/modpacks/all",
            "/api/v2/serverpacks/all",
            "/api/v2/runconfigs/all",
            "/api/v2/stats/downloads/modpacks/history",
            "/api/v2/events/all"
        )) {
            val answer = getAcrossSites("$path?size=1")
            assertEquals(200, answer.statusCode(), path)
            assertEquals("*", answer.headers().firstValue("Access-Control-Allow-Origin").orElse(""), path)
            val exposed = answer.headers().allValues("Access-Control-Expose-Headers")
                .flatMap { it.split(",") }.map { it.trim().lowercase() }
            assertTrue(exposed.containsAll(listOf("x-total-count", "link")), "$path exposes $exposed")
        }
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

    /** The event lists by server pack and by status page the same way as the list of all events. */
    @Test
    fun everyEventListIsWalkedTheSameWay() {
        val events = (0 until 250).map { index ->
            storedId(
                mongoTemplate.insert(
                    QueueEvent().apply {
                        modPackId = EVENTS_OF
                        serverPackId = EVENTS_OF_SERVER_PACK
                        status = ModPackStatus.CHECKED
                        message = "event $index"
                        timestamp = sameMoment
                    }
                ).id
            )
        }

        assertWalkedWhole("/api/v2/events/all", events)
        assertWalkedWhole("/api/v2/events/serverpack/$EVENTS_OF_SERVER_PACK", events)
        assertWalkedWhole("/api/v2/events/status/CHECKED", events)
    }

    /**
     * A refused page is answered 400 as a `ProblemDetail` naming what is wrong, never a 500 and never a redirect: a page or
     * size out of range, malformed, or given twice, the second time with its name percent-encoded.
     */
    @Test
    fun aPageOrSizeOutOfRangeOrMalformedIsA400ProblemDetail() {
        for (query in listOf("size=101", "size=0", "size=-5", "size=abc", "page=-1", "page=x", "page=0", "size=5&%73ize=6", "after=x", "after=")) {
            val answer = get("/api/v2/modpacks/all?$query")
            assertEquals(400, answer.statusCode(), "$query answered ${answer.statusCode()}: ${answer.body()}")
            assertTrue(answer.headers().firstValue("Content-Type").orElse("").startsWith("application/problem+json"), query)
            assertEquals(400, json.readTree(answer.body())["status"].asInt(), query)
        }
        val detail = json.readTree(get("/api/v2/modpacks/all?size=101").body())["detail"].asText()
        assertTrue(detail.contains("size must be from 1 to 100"), detail)
    }

    private companion object {
        /** The `next` link's target, read as RFC 8288 writes a link rather than by splitting the header on commas. */
        val NEXT_LINK = Regex("<([^>]*)>\\s*;\\s*rel=\"?next\"?")

        const val EVENTS_OF = "pagingitmodpack"
        const val EVENTS_OF_SERVER_PACK = "pagingitserverpack"
        const val SERVER_PACKS_OF = "paging-it-modpack"
        const val RUN_CONFIGS_FOR = "paging-it"
    }
}
