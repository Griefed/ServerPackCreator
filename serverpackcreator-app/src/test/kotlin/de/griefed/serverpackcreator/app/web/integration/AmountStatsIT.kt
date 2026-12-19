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

import de.griefed.serverpackcreator.app.web.serverpack.ServerPack
import de.griefed.serverpackcreator.app.web.serverpack.customizing.RunConfiguration
import de.griefed.serverpackcreator.app.web.stats.packs.AmountStatsService
import de.griefed.serverpackcreator.app.web.WebService
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query

/** The packs MongoDB tallies for the dashboard are the maps the JVM tallies over the very same server packs. */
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
internal class AmountStatsIT {

    @Autowired
    private lateinit var mongoTemplate: MongoTemplate

    @Autowired
    private lateinit var amountStatsService: AmountStatsService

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

    /** Store a run configuration and track it for the [removeWhatWasInserted] cleanup. */
    private fun store(runConfiguration: RunConfiguration): RunConfiguration {
        mongoTemplate.insert(runConfiguration)
        insertedIds += RunConfiguration::class.java to storedId(runConfiguration.id)
        return runConfiguration
    }

    /** Store a server pack and track it for the [removeWhatWasInserted] cleanup. */
    private fun store(serverPack: ServerPack): ServerPack {
        mongoTemplate.insert(serverPack)
        insertedIds += ServerPack::class.java to storedId(serverPack.id)
        return serverPack
    }

    /** The three tallies the JVM produces over the whole server-pack collection, as the service used to compute them. */
    private fun jvmTally(): Triple<Map<String, Int>, Map<String, Int>, Map<String, Int>> {
        val runConfigurations = mongoTemplate.findAll(ServerPack::class.java).mapNotNull { it.runConfiguration }
        return Triple(
            runConfigurations.groupingBy { it.minecraftVersion }.eachCount(),
            runConfigurations.groupingBy { it.modloader }.eachCount(),
            runConfigurations.groupingBy { "${it.modloader}-${it.modloaderVersion}" }.eachCount()
        )
    }

    /**
     * The aggregation tallies what the JVM tallies over the same documents, including a pack whose reference resolves to
     * nothing and a pack without one, both of which leave all three maps.
     */
    @Test
    fun theTalliesAreWhatTheJvmTalliedOverTheSameServerPacks() {
        val forge = store(
            RunConfiguration("1.20.1", "Forge", "47.2.0", mutableListOf(), mutableListOf(), mutableListOf())
        )
        val neoForge = store(
            RunConfiguration("1.20.1", "NeoForge", "47.1.0", mutableListOf(), mutableListOf(), mutableListOf())
        )
        val fabric = store(
            RunConfiguration("1.21.1", "Fabric", "0.16.0", mutableListOf(), mutableListOf(), mutableListOf())
        )
        val gone = store(
            RunConfiguration("1.19.2", "Quilt", "0.20.0", mutableListOf(), mutableListOf(), mutableListOf())
        )
        store(ServerPack(0, forge, null, "pack", null, "amount-it"))
        store(ServerPack(0, forge, null, "pack", null, "amount-it"))
        store(ServerPack(0, neoForge, null, "pack", null, "amount-it"))
        store(ServerPack(0, fabric, null, "pack", null, "amount-it"))
        store(ServerPack(0, gone, null, "pack", null, "amount-it"))
        store(ServerPack(0, null, null, "pack", null, "amount-it"))
        mongoTemplate.remove(gone)

        val (minecraftVersions, modloaders, modloaderVersions) = jvmTally()
        val stats = amountStatsService.stats

        assertEquals(minecraftVersions, stats.minecraftVersions, "tallied by Minecraft version")
        assertEquals(modloaders, stats.modloaders, "tallied by modloader")
        assertEquals(modloaderVersions, stats.modloaderVersions, "tallied by modloader build")
        assertTrue((stats.modloaders["Forge"] ?: 0) >= 2, "the inserted Forge packs are in the tally")
    }
}
