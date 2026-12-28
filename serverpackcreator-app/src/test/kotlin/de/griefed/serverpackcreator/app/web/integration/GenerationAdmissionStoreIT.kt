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
import de.griefed.serverpackcreator.app.web.generation.GenerationAdmission
import de.griefed.serverpackcreator.app.web.generation.MongoGenerationAdmissionStore
import de.griefed.serverpackcreator.app.web.upload.HourlyLimiter
import de.griefed.serverpackcreator.app.web.upload.UploadAdmission
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The generation limit's records, asked of a real MongoDB, as [UploadAdmissionStoreIT] asks the upload limit's. The TTL
 * index exists once the application is ready, and the records sit in the `generationAdmission` collection HELP.md names,
 * apart from uploads'. A lookup returns only the client's own admissions younger than the window, and concurrent
 * requests from one address admit exactly the limit.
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
internal class GenerationAdmissionStoreIT {

    @Autowired
    private lateinit var mongoTemplate: MongoTemplate

    private val store by lazy { MongoGenerationAdmissionStore(mongoTemplate) }

    @AfterEach
    fun removeTheAdmissions() {
        mongoTemplate.remove(Query(), GenerationAdmission::class.java)
        mongoTemplate.remove(Query(), UploadAdmission::class.java)
    }

    @Test
    fun admissionsExpireAnHourAfterTheyHappened() {
        val indexes = mongoTemplate.indexOps(GenerationAdmission::class.java).indexInfo
        val expiring = indexes.filter { it.expireAfter.isPresent }

        assertEquals(listOf(listOf("at")), expiring.map { index -> index.indexFields.map { it.key } }, "indexes: $indexes")
        assertEquals(HourlyLimiter.WINDOW, expiring.single().expireAfter.get())
    }

    /** Operators are told to lift a limit by deleting records from `generationAdmission`, so that is where they are. */
    @Test
    fun admissionsAreKeptInTheGenerationAdmissionCollectionApartFromUploads() {
        store.record("203.0.113.7", Instant.parse("2027-03-27T12:55:00Z"))

        assertEquals(1L, mongoTemplate.getCollection("generationAdmission").countDocuments())
        assertEquals(0L, mongoTemplate.count(Query(), UploadAdmission::class.java), "a generation was recorded as an upload")
    }

    @Test
    fun aLookupReturnsOnlyTheClientsOwnAdmissionsYoungerThanTheWindow() {
        val now = Instant.parse("2027-03-27T12:55:00Z")
        val hourAgo = now.minus(HourlyLimiter.WINDOW)
        store.record("203.0.113.7", hourAgo)
        store.record("203.0.113.7", hourAgo.plusMillis(1))
        store.record("203.0.113.7", now.minus(Duration.ofMinutes(5)))
        store.record("198.51.100.1", now.minus(Duration.ofMinutes(5)))

        val found = store.admittedAfter("203.0.113.7", hourAgo).sorted()

        assertEquals(listOf(hourAgo.plusMillis(1), now.minus(Duration.ofMinutes(5))), found)
    }

    @Test
    fun concurrentRequestsAgainstTheDatabaseAdmitExactlyTheLimit() {
        val limiter = HourlyLimiter(true, 10, store, Clock.systemUTC())
        val threads = 16
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(threads)
        try {
            val decisions = (1..threads).map {
                pool.submit<HourlyLimiter.Admission> {
                    start.await()
                    limiter.admit("192.0.2.44")
                }
            }
            start.countDown()

            val admitted = decisions.map { it.get(60, TimeUnit.SECONDS) }.count { it == HourlyLimiter.Admission.Admitted }

            assertEquals(10, admitted, "admitted out of $threads concurrent requests")
            assertEquals(
                10L,
                mongoTemplate.count(Query(Criteria.where("clientKey").`is`("192.0.2.44")), GenerationAdmission::class.java)
            )
        } finally {
            pool.shutdownNow()
        }
    }
}
