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
import de.griefed.serverpackcreator.app.web.serverpack.ServerPack
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackRepository
import de.griefed.serverpackcreator.app.web.serverpack.customizing.RunConfiguration
import de.griefed.serverpackcreator.app.web.serverpack.runconfiguration.RunConfigurationRepository
import org.bson.Document
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.mongodb.core.MongoOperations
import org.springframework.data.mongodb.core.aggregation.Aggregation
import org.springframework.data.mongodb.core.aggregation.TypedAggregation
import org.springframework.stereotype.Service

/**
 * The dashboard's plain counts, computed per read: the three totals by `count()`, and the server packs tallied by their run
 * configuration in one aggregation, so no read loads a collection.
 */
@Service
class AmountStatsService @Autowired constructor(
    private val serverPackRepository: ServerPackRepository,
    private val modpackRepository: ModPackRepository,
    private val runConfigurationRepository: RunConfigurationRepository,
    private val mongoOperations: MongoOperations
) {
    /** The counts as of now — computed on every access, since nothing here is cached. */
    val stats: AmountStatsData
        get() {
            val tallies = mongoOperations.aggregate(
                tallies(mongoOperations.getCollectionName(RunConfiguration::class.java)),
                Document::class.java
            ).uniqueMappedResult
            return AmountStatsData(
                modpackRepository.count().toInt(),
                serverPackRepository.count().toInt(),
                runConfigurationRepository.count().toInt(),
                tally(tallies, MINECRAFT_VERSIONS),
                tally(tallies, MODLOADERS),
                tally(tallies, MODLOADER_VERSIONS)
            )
        }

    /** One of [tallies]' facets as value to count; empty when the facet, or the whole result, is absent. */
    private fun tally(tallies: Document?, facet: String): HashMap<String, Int> =
        tallies?.getList(facet, Document::class.java).orEmpty()
            .associateTo(HashMap()) { entry -> entry.getString("_id") to entry.getInteger("count") }

    /** The facets of [tallies] and how the pipeline is built. */
    companion object {
        /** Minecraft version to packs. */
        const val MINECRAFT_VERSIONS = "minecraftVersions"
        /** Modloader to packs. */
        const val MODLOADERS = "modloaders"
        /** Modloader build, `<modloader>-<version>`, to packs. */
        const val MODLOADER_VERSIONS = "modloaderVersions"

        /**
         * Server packs joined to their run configuration in [runConfigurations] by the reference's id, packs without one
         * or whose reference resolves to nothing left out, then counted per Minecraft version, modloader and build.
         */
        internal fun tallies(runConfigurations: String): TypedAggregation<ServerPack> = Aggregation.newAggregation(
            ServerPack::class.java,
            Aggregation.stage(Document("\$match", Document("runConfiguration", Document("\$ne", null)))),
            Aggregation.stage(Document("\$addFields", Document("runConfigurationId", referencedId("\$runConfiguration")))),
            Aggregation.stage(
                Document(
                    "\$lookup",
                    Document("from", runConfigurations).append("localField", "runConfigurationId")
                        .append("foreignField", "_id").append("as", "runConfig")
                )
            ),
            Aggregation.stage(Document("\$unwind", "\$runConfig")),
            Aggregation.stage(
                Document(
                    "\$facet",
                    Document(MINECRAFT_VERSIONS, countedBy(field("minecraftVersion")))
                        .append(MODLOADERS, countedBy(field("modloader")))
                        .append(
                            MODLOADER_VERSIONS,
                            countedBy(Document("\$concat", listOf(field("modloader"), "-", field("modloaderVersion"))))
                        )
                )
            )
        )

        /** The `$id` of the DBRef at [reference], which no field path can name. */
        private fun referencedId(reference: String) = Document(
            "\$arrayElemAt",
            listOf(
                Document(
                    "\$map",
                    Document(
                        "input",
                        Document(
                            "\$filter",
                            Document("input", Document("\$objectToArray", reference))
                                .append("cond", Document("\$eq", listOf("\$\$this.k", Document("\$literal", "\$id"))))
                        )
                    ).append("in", "\$\$this.v")
                ),
                0
            )
        )

        /** A run configuration's [name] as the entity reads it: an absent value is the empty string. */
        private fun field(name: String) = Document("\$ifNull", listOf("\$runConfig.$name", ""))

        /** One facet: the documents grouped by [key], each group's size as `count`. */
        private fun countedBy(key: Any) = listOf(
            Document("\$group", Document("_id", key).append("count", Document("\$sum", 1)))
        )
    }
}