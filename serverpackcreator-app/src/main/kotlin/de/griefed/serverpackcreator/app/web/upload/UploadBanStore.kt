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
package de.griefed.serverpackcreator.app.web.upload

import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update
import org.springframework.stereotype.Component
import java.time.Instant

/** Where upload bans are kept, so a ban survives a restart. */
interface UploadBanStore {

    /** When [clientKey]'s ban ends, if it ends strictly after [now]; `null` otherwise. */
    fun bannedUntil(clientKey: String, now: Instant): Instant?

    /** Bans [clientKey] until [until], replacing any earlier ban of it. */
    fun ban(clientKey: String, until: Instant)
}

/** The bans in MongoDB, one [UploadBan] document per banned key. */
@Component
class MongoUploadBanStore(private val mongoTemplate: MongoTemplate) : UploadBanStore {

    override fun bannedUntil(clientKey: String, now: Instant): Instant? =
        mongoTemplate.findOne(
            Query(Criteria.where("clientKey").`is`(clientKey).and("until").gt(now)),
            UploadBan::class.java
        )?.until

    override fun ban(clientKey: String, until: Instant) {
        mongoTemplate.upsert(
            Query(Criteria.where("clientKey").`is`(clientKey)),
            Update().set("until", until),
            UploadBan::class.java
        )
    }
}
