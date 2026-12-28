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

import de.griefed.serverpackcreator.app.web.modpack.ModPack
import de.griefed.serverpackcreator.app.web.modpack.ModPackDownload
import de.griefed.serverpackcreator.app.web.serverpack.ServerPack
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackDownload
import de.griefed.serverpackcreator.app.web.WebService
import de.griefed.serverpackcreator.app.web.stats.DailyCounts
import de.griefed.serverpackcreator.app.web.stats.creation.AmountPerDate
import de.griefed.serverpackcreator.app.web.stats.creation.CreationStatsService
import de.griefed.serverpackcreator.app.web.stats.downloads.DownloadStatsService
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Date

/** The per-day statistics MongoDB counts are the list the JVM's count produces over the same documents. */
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
internal class DailyCountsIT {

    @Autowired
    private lateinit var mongoTemplate: MongoTemplate

    private val instants = listOf(
        "2026-03-28T22:30:00Z", "2026-03-28T23:30:00Z", "2026-03-29T00:30:00Z",
        "2026-03-29T22:30:00Z", "2026-03-29T23:30:00Z", "2026-12-06T04:30:00Z",
        "2026-12-06T05:30:00Z", "2026-12-06T12:00:00Z", "2026-12-07T00:15:00Z"
    ).map { Date.from(Instant.parse(it)) }

    private val zones = listOf(ZoneId.of("Europe/Berlin"), ZoneOffset.ofHours(-5), ZoneOffset.UTC)

    private val insertedIds = mutableListOf<Pair<Class<*>, String>>()

    @AfterEach
    fun removeWhatWasInserted() {
        for ((type, ids) in insertedIds.groupBy({ it.first }, { it.second })) {
            mongoTemplate.remove(Query(Criteria.where("id").`in`(ids)), type)
        }
        insertedIds.clear()
    }

    /** The [id] MongoDB assigned a document it stored, which it always does. */
    private fun storedId(id: String?): String = requireNotNull(id) { "MongoDB stored a document without assigning an id" }

    /** The aggregation must return what AmountPerDate.perDay returns over this very collection, read newest first. */
    private fun <T : Any> assertCountedAsInTheJvm(type: Class<T>, field: String, dateOf: (T) -> Date) {
        val dates = mongoTemplate.findAll(type).map(dateOf).sortedDescending()
        for (zone in zones) {
            assertEquals(
                AmountPerDate.perDay(dates, zone),
                DailyCounts.of(mongoTemplate, type, field, zone),
                "${type.simpleName} counted in $zone"
            )
        }
    }

    private fun insertModPacks(): List<String> = instants.map { moment ->
        val pack = ModPack().apply { name = "daily-it"; dateCreated = moment }
        storedId(mongoTemplate.insert(pack).id).also { insertedIds += ModPack::class.java to it }
    }

    @Test
    fun everyStatisticCountsPerDayAsTheJvmCounted() {
        insertModPacks()
        instants.forEach { moment ->
            val pack = ServerPack(0, null, null, null, null, "daily-it").apply { dateCreated = moment }
            val id = storedId(mongoTemplate.insert(pack).id)
            insertedIds += ServerPack::class.java to id
        }
        val modPack = mongoTemplate.insert(ModPack().apply { name = "daily-it" })
        insertedIds += ModPack::class.java to storedId(modPack.id)
        val serverPack = mongoTemplate.insert(ServerPack(0, null, null, null, null, "daily-it"))
        insertedIds += ServerPack::class.java to storedId(serverPack.id)
        instants.forEach { moment ->
            val id = storedId(mongoTemplate.insert(ModPackDownload(modPack)).id)
            mongoTemplate.updateFirst(
                Query(Criteria.where("id").`is`(id)),
                Update().set(DownloadStatsService.COUNTED_BY, moment),
                ModPackDownload::class.java
            )
            insertedIds += ModPackDownload::class.java to id
        }
        instants.forEach { moment ->
            val id = storedId(mongoTemplate.insert(ServerPackDownload(serverPack)).id)
            mongoTemplate.updateFirst(
                Query(Criteria.where("id").`is`(id)),
                Update().set(DownloadStatsService.COUNTED_BY, moment),
                ServerPackDownload::class.java
            )
            insertedIds += ServerPackDownload::class.java to id
        }

        assertCountedAsInTheJvm(ModPack::class.java, CreationStatsService.COUNTED_BY) { it.dateCreated }
        assertCountedAsInTheJvm(ServerPack::class.java, CreationStatsService.COUNTED_BY) { it.dateCreated }
        assertCountedAsInTheJvm(ModPackDownload::class.java, DownloadStatsService.COUNTED_BY) { it.downloadedAt }
        assertCountedAsInTheJvm(ServerPackDownload::class.java, DownloadStatsService.COUNTED_BY) { it.downloadedAt }
    }

    /** The summer-time change on 2026-03-29 moves which day two of the instants fall on in Berlin. */
    @Test
    fun aDayIsTheDayOfTheZoneAskedFor() {
        insertModPacks()

        assertEquals(
            listOf(AmountPerDate(2, "2026-03-30"), AmountPerDate(2, "2026-03-29"), AmountPerDate(1, "2026-03-28")),
            DailyCounts.of(mongoTemplate, ModPack::class.java, CreationStatsService.COUNTED_BY, ZoneId.of("Europe/Berlin"))
                .filter { it.date.startsWith("2026-03") }
        )
    }
}
