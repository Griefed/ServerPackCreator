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

import de.griefed.serverpackcreator.api.config.ModpackSource
import de.griefed.serverpackcreator.app.web.WebService
import de.griefed.serverpackcreator.app.web.modpack.ModPack
import de.griefed.serverpackcreator.app.web.modpack.ModPackDownload
import de.griefed.serverpackcreator.app.web.modpack.ModPackRepository
import de.griefed.serverpackcreator.app.web.modpack.ModPackService
import de.griefed.serverpackcreator.app.web.modpack.ModPackStatus
import de.griefed.serverpackcreator.app.web.serverpack.ServerPack
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackDownload
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackRepository
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.query.Query

/**
 * A modpack's generation progress and the cleanup's removal of a server pack, asked of a real MongoDB. Each is written
 * field by field from a copy read earlier, as the generation queue and the cleanup hold one. So neither undoes what was
 * written since the copy was read, a download counted or another build's server pack, and neither brings back a
 * modpack deleted meanwhile.
 *
 * Shares [CountingIT]'s property set exactly, so Spring's context cache serves both from one boot. Skipped where
 * `mongod` cannot start (see [EmbeddedMongoAvailable]); a skipped run has not checked any of this.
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
internal class ModPackFieldUpdatesIT {

    @Autowired
    private lateinit var mongoTemplate: MongoTemplate

    @Autowired
    private lateinit var modPackService: ModPackService

    @Autowired
    private lateinit var modPackRepository: ModPackRepository

    @Autowired
    private lateinit var serverPackRepository: ServerPackRepository

    @AfterEach
    fun removeWhatTheTestsWrote() {
        for (type in listOf(ServerPack::class.java, ServerPackDownload::class.java, ModPack::class.java, ModPackDownload::class.java)) {
            mongoTemplate.remove(Query(), type)
        }
    }

    private fun storedModPack(): String =
        modPackRepository.save(ModPack().apply { name = "pack.zip"; status = ModPackStatus.QUEUED }).id!!

    private fun storedServerPack(name: String, modpackId: String): ServerPack =
        serverPackRepository.save(ServerPack(1L, null, null, name, null, modpackId))

    /** The modpack as stored now, which is also how a generation request or the cleanup reads its copy. */
    private fun read(id: String): ModPack = modPackRepository.findById(id).orElseThrow()

    @Test
    fun progressWrittenFromAnOlderCopyKeepsWhatWasWrittenSince() {
        val id = storedModPack()
        val stepsCopy = read(id)
        modPackService.updateDownloadStats(read(id))
        val other = storedServerPack("other.zip", id)
        modPackService.recordProgress(read(id).apply { status = ModPackStatus.GENERATED }, other)

        modPackService.recordProgress(stepsCopy.apply { status = ModPackStatus.CHECKING })

        val stored = read(id)
        assertEquals(ModPackStatus.CHECKING, stored.status)
        assertEquals(1, stored.downloads, "the download counted since the copy was read was lost")
        assertEquals(listOf(other.id), stored.serverPacks.map { it.id }, "another build's server pack was lost")
    }

    /** Two builds of one modpack, each holding a copy read before either ended, both keep their server pack. */
    @Test
    fun twoBuildsOfOneModpackKeepBothServerPacks() {
        val id = storedModPack()
        val first = read(id)
        val second = read(id)
        val firstPack = storedServerPack("first.zip", id)
        val secondPack = storedServerPack("second.zip", id)

        modPackService.recordProgress(first.apply { status = ModPackStatus.GENERATED }, firstPack)
        modPackService.recordProgress(second.apply { status = ModPackStatus.GENERATED }, secondPack)

        val listed = read(id).serverPacks
        assertEquals(2, listed.size, "listed: ${listed.map { it.id }}")
        assertEquals(setOf(firstPack.id, secondPack.id), listed.map { it.id }.toSet())
        assertEquals(setOf("first.zip", "second.zip"), listed.map { it.fileName }.toSet(), "a listed server pack did not resolve")
    }

    @Test
    fun aServerPackRecordedTwiceIsListedOnce() {
        val id = storedModPack()
        val pack = storedServerPack("pack.zip", id)

        modPackService.recordProgress(read(id), pack)
        modPackService.recordProgress(read(id), pack)

        assertEquals(listOf(pack.id), read(id).serverPacks.map { it.id })
    }

    /** What the check found out about the modpack is written with its status. */
    @Test
    fun theProjectTheCheckFoundIsWritten() {
        val id = storedModPack()

        modPackService.recordProgress(read(id).apply {
            status = ModPackStatus.CHECKED
            projectID = "123"
            versionID = "456"
            source = ModpackSource.CURSEFORGE
        })

        val stored = read(id)
        assertEquals(
            listOf<Any>(ModPackStatus.CHECKED, "123", "456", ModpackSource.CURSEFORGE),
            listOf<Any>(stored.status, stored.projectID, stored.versionID, stored.source)
        )
    }

    /** A build whose copy predates another build's check leaves the project that check found as it is. */
    @Test
    fun aStaleCopyLeavesTheProjectAnotherBuildFound() {
        val id = storedModPack()
        val staleCopy = read(id)
        modPackService.recordProgress(read(id).apply {
            status = ModPackStatus.CHECKED
            projectID = "123"
            versionID = "456"
            source = ModpackSource.CURSEFORGE
        })

        modPackService.recordProgress(staleCopy.apply { status = ModPackStatus.CHECKING })

        val stored = read(id)
        assertEquals(ModPackStatus.CHECKING, stored.status)
        assertEquals(
            listOf<Any>("123", "456", ModpackSource.CURSEFORGE),
            listOf<Any>(stored.projectID, stored.versionID, stored.source),
            "the stale copy reset the project"
        )
    }

    /**
     * Neither write brings back a modpack deleted since its copy was read, by the nightly cleanup say, and the progress
     * write answers that it found nothing to write to.
     */
    @Test
    fun aModpackDeletedMeanwhileStaysDeleted() {
        val id = storedModPack()
        val copy = read(id)
        val pack = storedServerPack("pack.zip", id)
        assertTrue(modPackService.recordProgress(read(id).apply { status = ModPackStatus.CHECKING }), "a stored modpack was not found")
        modPackRepository.deleteById(id)

        assertFalse(modPackService.recordProgress(copy.apply { status = ModPackStatus.ERROR }), "a deleted modpack was found")
        modPackService.removeServerPack(copy, pack)

        assertTrue(modPackRepository.findById(id).isEmpty, "a deleted modpack was written again")
    }

    /** Removing one server pack keeps the others and the downloads written since the cleanup read its copy. */
    @Test
    fun removingAServerPackKeepsTheOthersAndTheDownloads() {
        val id = storedModPack()
        val gone = storedServerPack("gone.zip", id)
        val kept = storedServerPack("kept.zip", id)
        modPackService.recordProgress(read(id), gone)
        val cleanupsCopy = read(id)
        modPackService.recordProgress(read(id), kept)
        modPackService.updateDownloadStats(read(id))

        modPackService.removeServerPack(cleanupsCopy, gone)

        val stored = read(id)
        assertEquals(listOf(kept.id), stored.serverPacks.map { it.id })
        assertEquals(1, stored.downloads, "the download counted since the copy was read was lost")
    }
}
