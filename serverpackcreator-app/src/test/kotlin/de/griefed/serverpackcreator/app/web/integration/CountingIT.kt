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
import de.griefed.serverpackcreator.app.web.modpack.ModPack
import de.griefed.serverpackcreator.app.web.modpack.ModPackDownload
import de.griefed.serverpackcreator.app.web.modpack.ModPackRepository
import de.griefed.serverpackcreator.app.web.modpack.ModPackService
import de.griefed.serverpackcreator.app.web.serverpack.ServerPack
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackDownload
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackRepository
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackService
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.query.Query
import org.springframework.http.HttpStatus
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Votes and download counts asked of a real MongoDB: every one of many concurrent votes and downloads is counted, and a
 * vote or a download for a pack that is gone, deleted by a reset say, creates nothing.
 *
 * Shares [WebPersistenceIT]'s property set exactly, so Spring's context cache serves both from one boot. Skipped where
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
internal class CountingIT {

    @Autowired
    private lateinit var mongoTemplate: MongoTemplate

    @Autowired
    private lateinit var serverPackService: ServerPackService

    @Autowired
    private lateinit var modPackService: ModPackService

    @Autowired
    private lateinit var serverPackRepository: ServerPackRepository

    @Autowired
    private lateinit var modPackRepository: ModPackRepository

    @AfterEach
    fun removeWhatTheTestsWrote() {
        for (type in listOf(ServerPack::class.java, ServerPackDownload::class.java, ModPack::class.java, ModPackDownload::class.java)) {
            mongoTemplate.remove(Query(), type)
        }
    }

    /** Runs [action] [times] times on sixteen threads released together, and waits for every run. */
    private fun concurrently(times: Int, action: () -> Unit) {
        val pool = Executors.newFixedThreadPool(16)
        try {
            val start = CountDownLatch(1)
            val runs = (1..times).map { pool.submit { start.await(); action() } }
            start.countDown()
            runs.forEach { run -> run.get(60, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
    }

    private fun storedServerPack(): ServerPack =
        serverPackRepository.save(ServerPack(1L, null, null, "pack.zip", null, "modpack"))

    @Test
    fun everyOneOfManyConcurrentVotesIsCounted() {
        val id = storedServerPack().id!!

        concurrently(100) { serverPackService.voteForServerPack(id, "up") }

        assertEquals(100, serverPackRepository.findById(id).get().confirmedWorking)
    }

    @Test
    fun everyOneOfManyConcurrentDownloadsIsCountedAndRecorded() {
        val serverPackId = storedServerPack().id!!
        val modPack = modPackRepository.save(ModPack())

        concurrently(100) { serverPackService.updateDownloadStats(serverPackId) }
        concurrently(100) { modPackService.updateDownloadStats(modPack) }

        assertEquals(100, serverPackRepository.findById(serverPackId).get().downloads)
        assertEquals(100, modPackRepository.findById(modPack.id!!).get().downloads)
        assertEquals(100L, mongoTemplate.count(Query(), ServerPackDownload::class.java))
        assertEquals(100L, mongoTemplate.count(Query(), ModPackDownload::class.java))
    }

    @Test
    fun aVoteOrADownloadForAPackThatIsGoneCreatesNothing() {
        val serverPackId = storedServerPack().id!!
        val modPack = modPackRepository.save(ModPack())
        serverPackRepository.deleteById(serverPackId)
        modPackRepository.deleteById(modPack.id!!)

        assertEquals(HttpStatus.NOT_FOUND, serverPackService.voteForServerPack(serverPackId, "up").statusCode)
        assertEquals(HttpStatus.NOT_FOUND, serverPackService.voteForServerPack(serverPackId, "sideways").statusCode)
        assertTrue(serverPackService.updateDownloadStats(serverPackId).isEmpty)
        assertTrue(modPackService.updateDownloadStats(modPack).isEmpty)

        for (type in listOf(ServerPack::class.java, ServerPackDownload::class.java, ModPack::class.java, ModPackDownload::class.java)) {
            assertEquals(0L, mongoTemplate.count(Query(), type), "${type.simpleName} gained a document")
        }
    }

    @Test
    fun aMalformedVoteForAStoredPackIsABadRequestAndCountsNothing() {
        val id = storedServerPack().id!!

        assertEquals(HttpStatus.BAD_REQUEST, serverPackService.voteForServerPack(id, "sideways").statusCode)
        assertEquals(HttpStatus.OK, serverPackService.voteForServerPack(id, "DOWN").statusCode)

        assertEquals(-1, serverPackRepository.findById(id).get().confirmedWorking)
    }
}
