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
import org.springframework.stereotype.Component
import java.time.Instant

/** Where admitted uploads are recorded, so the limit survives a restart. */
interface UploadAdmissionStore {

    /** When each of [clientKey]'s uploads admitted strictly after [since] was admitted, in no particular order. */
    fun admittedAfter(clientKey: String, since: Instant): List<Instant>

    /** Records that an upload counting against [clientKey] was admitted [at]. */
    fun record(clientKey: String, at: Instant)
}

/** The admissions in MongoDB, one [UploadAdmission] document each. */
@Component
class MongoUploadAdmissionStore(private val mongoTemplate: MongoTemplate) : UploadAdmissionStore {

    override fun admittedAfter(clientKey: String, since: Instant): List<Instant> =
        mongoTemplate.find(
            Query(Criteria.where("clientKey").`is`(clientKey).and("at").gt(since)),
            UploadAdmission::class.java
        ).map { it.at }

    override fun record(clientKey: String, at: Instant) {
        mongoTemplate.insert(UploadAdmission(clientKey, at))
    }
}
