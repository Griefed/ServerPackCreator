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
package de.griefed.serverpackcreator.app.web.stats.packs

import de.griefed.serverpackcreator.app.web.modpack.ModPackRepository
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackRepository
import de.griefed.serverpackcreator.app.web.serverpack.customizing.RunConfiguration
import de.griefed.serverpackcreator.app.web.serverpack.runconfiguration.RunConfigurationRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.bson.Document
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.springframework.data.mongodb.core.MongoOperations
import org.springframework.data.mongodb.core.aggregation.Aggregation
import org.springframework.data.mongodb.core.aggregation.AggregationResults
import org.springframework.data.mongodb.core.aggregation.TypedAggregation

/**
 * Tests for [AmountStatsService], which serves the public `/api/v2/stats` endpoint.
 *
 * The tallies are what the endpoint is for; the **cost** of producing them is what these pin. Every
 * `findAll()` here drags a whole collection into memory along with its eagerly-resolved `@DBRef`
 * graph — a `ServerPack` pulls its `RunConfiguration`, which pulls that config's start-arguments,
 * clientside mods (~550 on the default list) and whitelist. Doing it four times to answer one request
 * is four times that traffic, three of them only to learn a number the database can count itself.
 *
 * Repository call-shape is deliberately part of the contract here, unlike in `RunConfigurationServiceTest`
 * where lookup counts were left unpinned as an implementation detail: for this service the shape *is*
 * the defect being fixed.
 */
/**
 * Tests for [AmountStatsService], serving the public `/api/v2/stats/packs` endpoint: the totals come from `count()`, the
 * tallies from one aggregation, and no repository loads a collection. AmountStatsIT holds the tallies to a real MongoDB.
 */
internal class AmountStatsServiceTest {

    private val serverPackRepository = mockk<ServerPackRepository>()
    private val modpackRepository = mockk<ModPackRepository>()
    private val runConfigurationRepository = mockk<RunConfigurationRepository>()
    private val mongoOperations = mockk<MongoOperations>()
    private val amountStatsService =
        AmountStatsService(serverPackRepository, modpackRepository, runConfigurationRepository, mongoOperations)

    private fun answering(tallies: Document?) {
        every { mongoOperations.getCollectionName(RunConfiguration::class.java) } returns "runConfiguration"
        every { mongoOperations.aggregate(any<TypedAggregation<*>>(), Document::class.java) } returns
            AggregationResults(listOfNotNull(tallies), Document())
        every { serverPackRepository.count() } returns 4L
        every { modpackRepository.count() } returns 7L
        every { runConfigurationRepository.count() } returns 3L
    }

    private fun counted(vararg entries: Pair<String, Int>) =
        entries.map { (value, count) -> Document("_id", value).append("count", count) }

    /** The totals are counts and the tallies are the aggregation's facets, and nothing loads a collection. */
    @Test
    fun theTotalsAreCountedAndTheTalliesAggregated() {
        answering(
            Document(AmountStatsService.MINECRAFT_VERSIONS, counted("1.20.1" to 3, "1.21.1" to 1))
                .append(AmountStatsService.MODLOADERS, counted("Forge" to 2, "NeoForge" to 1, "Fabric" to 1))
                .append(
                    AmountStatsService.MODLOADER_VERSIONS,
                    counted("Forge-47.2.0" to 2, "NeoForge-47.1.0" to 1, "Fabric-0.16.0" to 1)
                )
        )

        val stats = amountStatsService.stats

        Assertions.assertEquals(7, stats.modPacks)
        Assertions.assertEquals(4, stats.serverPacks)
        Assertions.assertEquals(3, stats.runConfigurations)
        Assertions.assertEquals(mapOf("1.20.1" to 3, "1.21.1" to 1), stats.minecraftVersions)
        Assertions.assertEquals(mapOf("Forge" to 2, "NeoForge" to 1, "Fabric" to 1), stats.modloaders)
        Assertions.assertEquals(
            mapOf("Forge-47.2.0" to 2, "NeoForge-47.1.0" to 1, "Fabric-0.16.0" to 1), stats.modloaderVersions
        )
        verify(exactly = 0) { serverPackRepository.findAll() }
        verify(exactly = 0) { modpackRepository.findAll() }
        verify(exactly = 0) { runConfigurationRepository.findAll() }
    }

    /** An empty collection yields no facet document at all, and the tallies are then empty rather than a failure. */
    @Test
    fun noTalliesMakeEmptyMaps() {
        answering(null)

        val stats = amountStatsService.stats

        Assertions.assertTrue(stats.minecraftVersions.isEmpty())
        Assertions.assertTrue(stats.modloaders.isEmpty())
        Assertions.assertTrue(stats.modloaderVersions.isEmpty())
    }

    /** The pipeline joins by the reference's `$id`, drops what does not resolve, and counts the three facets. */
    @Test
    fun thePipelineJoinsByTheReferencesIdAndCountsEachFacet() {
        val stages = AmountStatsService.tallies("runConfiguration").toPipeline(Aggregation.DEFAULT_CONTEXT)

        Assertions.assertEquals(
            listOf("\$match", "\$addFields", "\$lookup", "\$unwind", "\$facet"),
            stages.map { it.keys.single() }
        )
        Assertions.assertEquals(
            Document("from", "runConfiguration").append("localField", "runConfigurationId")
                .append("foreignField", "_id").append("as", "runConfig"),
            stages[2]["\$lookup"]
        )
        Assertions.assertEquals(
            setOf(
                AmountStatsService.MINECRAFT_VERSIONS,
                AmountStatsService.MODLOADERS,
                AmountStatsService.MODLOADER_VERSIONS
            ),
            (stages[4]["\$facet"] as Document).keys
        )
    }
}
