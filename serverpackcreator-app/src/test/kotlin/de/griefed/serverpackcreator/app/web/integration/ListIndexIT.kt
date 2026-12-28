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

import de.griefed.serverpackcreator.app.web.Paging
import de.griefed.serverpackcreator.app.web.Scroll
import de.griefed.serverpackcreator.app.web.WebService
import de.griefed.serverpackcreator.app.web.modpack.ModPack
import de.griefed.serverpackcreator.app.web.modpack.ModPackDownload
import de.griefed.serverpackcreator.app.web.modpack.ModPackService
import de.griefed.serverpackcreator.app.web.modpack.ModPackStatus
import de.griefed.serverpackcreator.app.web.serverpack.ServerPack
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackDownload
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackService
import de.griefed.serverpackcreator.app.web.serverpack.customizing.RunConfiguration
import de.griefed.serverpackcreator.app.web.serverpack.runconfiguration.RunConfigurationService
import de.griefed.serverpackcreator.app.web.stats.downloads.DownloadStatsService
import de.griefed.serverpackcreator.app.web.task.EventService
import de.griefed.serverpackcreator.app.web.task.QueueEvent
import org.bson.Document
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.data.domain.ScrollPosition
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query

/**
 * MongoDB reads a window of every list route through the index its entity declares, never sorting the collection: the
 * plan it picks for the route's filter, order and cursor, a window in, scans the index and has no `SORT` stage. Each collection
 * holds rows the filter excludes, so the planner has a reason to prefer the filter's own index.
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
internal class ListIndexIT {

    @Autowired
    private lateinit var mongoTemplate: MongoTemplate

    private val downloadedModPacks = mutableListOf<ModPack>()
    private val downloadedServerPacks = mutableListOf<ServerPack>()

    /** Removes the downloads first, by the packs they reference, while those packs still exist. */
    @AfterEach
    fun removeWhatWasInserted() {
        downloadedModPacks.forEach { pack -> mongoTemplate.remove(Query(Criteria.where("modPack").`is`(pack)), ModPackDownload::class.java) }
        downloadedServerPacks.forEach { pack -> mongoTemplate.remove(Query(Criteria.where("serverPack").`is`(pack)), ServerPackDownload::class.java) }
        mongoTemplate.remove(Query(Criteria.where("message").regex("^list-index-it")), QueueEvent::class.java)
        mongoTemplate.remove(Query(Criteria.where("name").regex("^list-index-it")), ModPack::class.java)
        mongoTemplate.remove(Query(Criteria.where("modpackId").`is`(MARK)), ServerPack::class.java)
        mongoTemplate.remove(Query(Criteria.where("minecraftVersion").`is`(MARK)), RunConfiguration::class.java)
    }

    /**
     * Asserts that the window after the first of [type] in [order], filtered by [criteria], is read through the index
     * [name] without sorting: the server's own profile of the query [Paging.read] sends after a cursor, since that query's
     * keyset filter is what the planner chooses an index for.
     */
    private fun assertReadThrough(name: String, type: Class<*>, order: Sort, criteria: Criteria? = null) {
        val database = mongoTemplate.db
        val collection = mongoTemplate.getCollectionName(type)
        val first = Paging.read(mongoTemplate, type, criteria, Scroll(ScrollPosition.keyset(), 2, order))
        val after = checkNotNull(first.next) { "${type.simpleName} has no second window to profile" }
        database.runCommand(Document("profile", 2))
        try {
            Paging.read(mongoTemplate, type, criteria, Scroll(after, 2, order))
        } finally {
            database.runCommand(Document("profile", 0))
        }
        val profiled = checkNotNull(
            database.getCollection("system.profile")
                .find(Document("ns", "${database.name}.$collection").append("op", "query"))
                .sort(Document("ts", -1)).first()
        ) { "no query on $collection was profiled" }
        val keys = checkNotNull(mongoTemplate.getCollection(collection).listIndexes().firstOrNull { it["name"] == name }) {
            "$collection has no index '$name'"
        }.get("key", Document::class.java)
        val pattern = keys.entries.joinToString(", ", "IXSCAN { ", " }") { (field, direction) -> "$field: $direction" }
        val label = "${type.simpleName} ${profiled["command"]}: ${profiled["planSummary"]}"
        assertTrue(profiled["hasSortStage"] != true, "sorted in memory, $label")
        assertTrue(profiled["planSummary"].toString().contains(pattern), "not read through '$name' ($pattern), $label")
    }

    @Test
    fun theModpackServerPackAndRunConfigurationListsAreReadThroughAnIndex() {
        repeat(20) { index ->
            mongoTemplate.insert(ModPack().apply { name = "list-index-it-$index" })
            mongoTemplate.insert(ServerPack(0, null, null, null, null, MARK))
            mongoTemplate.insert(RunConfiguration(MARK, "Forge", "47.2.0", mutableListOf(), mutableListOf(), mutableListOf()))
        }

        assertReadThrough("newestFirst", ModPack::class.java, ModPackService.ORDER)
        assertReadThrough("newestFirst", ServerPack::class.java, ServerPackService.ORDER)
        assertReadThrough("_id_", RunConfiguration::class.java, RunConfigurationService.ORDER)
    }

    @Test
    fun everyEventListIsReadThroughItsIndex() {
        repeat(300) { index ->
            mongoTemplate.insert(QueueEvent().apply {
                modPackId = "other$index"
                serverPackId = "other$index"
                status = ModPackStatus.QUEUED
                message = "list-index-it $index"
            })
        }
        repeat(5) { index ->
            mongoTemplate.insert(QueueEvent().apply {
                modPackId = "wanted"
                serverPackId = "wanted"
                status = ModPackStatus.ERROR
                message = "list-index-it wanted $index"
            })
        }

        assertReadThrough("newestFirst", QueueEvent::class.java, EventService.ORDER)
        assertReadThrough("modPackNewestFirst", QueueEvent::class.java, EventService.ORDER, Criteria.where("modPackId").`is`("wanted"))
        assertReadThrough("serverPackNewestFirst", QueueEvent::class.java, EventService.ORDER, Criteria.where("serverPackId").`is`("wanted"))
        assertReadThrough("statusNewestFirst", QueueEvent::class.java, EventService.ORDER, Criteria.where("status").`is`(ModPackStatus.ERROR))
    }

    /** A pack's history is a query on its `@DBRef`, which its index serves by the reference's whole value. */
    @Test
    fun everyDownloadHistoryIsReadThroughItsIndex() {
        val wantedModPack = mongoTemplate.insert(ModPack().apply { name = "list-index-it-wanted" })
        val otherModPack = mongoTemplate.insert(ModPack().apply { name = "list-index-it-other" })
        val wantedServerPack = mongoTemplate.insert(ServerPack(0, null, null, null, null, MARK))
        val otherServerPack = mongoTemplate.insert(ServerPack(0, null, null, null, null, MARK))
        downloadedModPacks += listOf(wantedModPack, otherModPack)
        downloadedServerPacks += listOf(wantedServerPack, otherServerPack)
        repeat(300) {
            mongoTemplate.insert(ModPackDownload(otherModPack))
            mongoTemplate.insert(ServerPackDownload(otherServerPack))
        }
        repeat(5) {
            mongoTemplate.insert(ModPackDownload(wantedModPack))
            mongoTemplate.insert(ServerPackDownload(wantedServerPack))
        }

        assertReadThrough("newestFirst", ModPackDownload::class.java, DownloadStatsService.HISTORY_ORDER)
        assertReadThrough("newestFirst", ServerPackDownload::class.java, DownloadStatsService.HISTORY_ORDER)
        assertReadThrough(
            "modPackNewestFirst", ModPackDownload::class.java, DownloadStatsService.HISTORY_ORDER,
            Criteria.where("modPack").`is`(wantedModPack)
        )
        assertReadThrough(
            "serverPackNewestFirst", ServerPackDownload::class.java, DownloadStatsService.HISTORY_ORDER,
            Criteria.where("serverPack").`is`(wantedServerPack)
        )
    }

    private companion object {
        const val MARK = "list-index-it"
    }
}
