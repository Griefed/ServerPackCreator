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
import de.griefed.serverpackcreator.app.web.upload.UploadBan
import de.griefed.serverpackcreator.app.web.upload.UploadBanStore
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.query.Query
import java.time.Duration
import java.time.Instant

/**
 * The bans, asked of a real MongoDB: the TTL index exists once the application is ready, a ban counts strictly before
 * its end and not at it, and banning a key again replaces its ban rather than adding a second one.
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
internal class UploadBanStoreIT {

    @Autowired
    private lateinit var mongoTemplate: MongoTemplate

    @Autowired
    private lateinit var store: UploadBanStore

    @AfterEach
    fun removeTheBans() {
        mongoTemplate.remove(Query(), UploadBan::class.java)
    }

    @Test
    fun aBanExpiresAtItsOwnEnd() {
        val indexes = mongoTemplate.indexOps(UploadBan::class.java).indexInfo
        val expiring = indexes.filter { it.expireAfter.isPresent }

        assertEquals(listOf(listOf("until")), expiring.map { index -> index.indexFields.map { it.key } }, "indexes: $indexes")
        assertEquals(Duration.ZERO, expiring.single().expireAfter.get())
    }

    @Test
    fun aBanCountsUntilItsEndAndNotAtIt() {
        val until = Instant.parse("2027-03-28T12:00:00Z")
        store.ban("203.0.113.7", until)

        assertEquals(until, store.bannedUntil("203.0.113.7", until.minusMillis(1)))
        assertNull(store.bannedUntil("203.0.113.7", until))
        assertNull(store.bannedUntil("198.51.100.1", until.minusMillis(1)))
    }

    @Test
    fun banningAKeyAgainReplacesItsBan() {
        store.ban("203.0.113.7", Instant.parse("2027-03-28T12:00:00Z"))
        store.ban("203.0.113.7", Instant.parse("2027-03-28T18:00:00Z"))

        assertEquals(1L, mongoTemplate.count(Query(), UploadBan::class.java))
        assertEquals(
            Instant.parse("2027-03-28T18:00:00Z"),
            store.bannedUntil("203.0.113.7", Instant.parse("2027-03-28T13:00:00Z"))
        )
    }
}
