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

import de.griefed.serverpackcreator.app.web.WebService
import de.griefed.serverpackcreator.app.web.reset.ResetCollections
import de.griefed.serverpackcreator.app.web.reset.ResetStore
import org.bson.Document
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.gridfs.GridFsTemplate
import java.io.ByteArrayInputStream

/**
 * The database half of a reset, asked of a real MongoDB: every allow-listed collection and every GridFS file goes,
 * every other collection stays, and the collections keep their indexes.
 *
 * Shares [WebPersistenceIT]'s property set exactly, so Spring's context cache serves both from one boot. Skipped
 * where `mongod` cannot start (see [EmbeddedMongoAvailable]); a skipped run has not checked any of this.
 */
@ExtendWith(EmbeddedMongoAvailable::class)
@SpringBootTest(
    classes = [WebService::class],
    properties = [
        "de.griefed.serverpackcreator.spring.schedules.database.cleanup=-",
        "de.griefed.serverpackcreator.spring.schedules.files.cleanup=-",
        "de.griefed.serverpackcreator.spring.schedules.reset=-",
        "de.griefed.serverpackcreator.spring.schedules.versions.refresh=-",
        EmbeddedMongoAvailable.VERSION_PROPERTY,
        EmbeddedMongoAvailable.START_TIMEOUT_PROPERTY
    ]
)
internal class ResetStoreIT {

    @Autowired
    private lateinit var mongoTemplate: MongoTemplate

    @Autowired
    private lateinit var gridFsTemplate: GridFsTemplate

    @Autowired
    private lateinit var resetStore: ResetStore

    /** A collection on neither list, standing for everything the allow-list does not name. */
    private val unlistedCollection = "resetStoreItUnlisted"

    @AfterEach
    fun dropTheProbe() {
        mongoTemplate.dropCollection(unlistedCollection)
    }

    private fun count(collection: String): Long = mongoTemplate.getCollection(collection).countDocuments()

    @Test
    fun theAllowListAndGridFsAreEmptiedAndEverythingElseStaysWithItsIndexes() {
        for (type in ResetCollections.WIPE) {
            mongoTemplate.insert(Document("probe", type.simpleName), mongoTemplate.getCollectionName(type))
        }
        val kept = ResetCollections.KEEP.map { mongoTemplate.getCollectionName(it) } + unlistedCollection
        for (collection in kept) {
            mongoTemplate.insert(Document("probe", collection), collection)
        }
        gridFsTemplate.store(ByteArrayInputStream("an archive".toByteArray()), "probe.zip")
        val indexesBefore = ResetCollections.WIPE.associateWith { type ->
            mongoTemplate.indexOps(type).indexInfo.map { it.name }.toSet()
        }

        val wipe = resetStore.wipe(ResetCollections.WIPE)

        for (type in ResetCollections.WIPE) {
            assertEquals(0L, count(mongoTemplate.getCollectionName(type)), "${type.simpleName} still holds documents")
        }
        assertEquals(0, gridFsTemplate.find(Query()).toList().size, "a GridFS file survived the reset")
        assertTrue(wipe.gridFsFiles >= 1, "the wipe reported no GridFS file removed: $wipe")
        for (collection in kept) {
            assertEquals(1L, count(collection), "$collection lost its document, but it is not on the allow-list")
        }
        for ((type, before) in indexesBefore) {
            assertEquals(
                before, mongoTemplate.indexOps(type).indexInfo.map { it.name }.toSet(),
                "the reset dropped ${type.simpleName}'s indexes, which are only created at startup"
            )
        }
    }

    @Test
    fun wipingAnEmptyDatabaseAgainSucceeds() {
        resetStore.wipe(ResetCollections.WIPE)

        val again = resetStore.wipe(ResetCollections.WIPE)

        assertEquals(0L, again.documents.values.sum())
        assertEquals(0L, again.gridFsFiles)
    }
}
