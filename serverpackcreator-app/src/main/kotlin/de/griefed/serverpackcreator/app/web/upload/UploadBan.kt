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

import org.springframework.data.mongodb.core.index.Indexed
import org.springframework.data.mongodb.core.mapping.Document
import org.springframework.data.mongodb.core.mapping.FieldType
import org.springframework.data.mongodb.core.mapping.MongoId
import java.time.Instant

/**
 * A ban on uploads from one client key, which ends at [until]. MongoDB's TTL monitor removes it then; that is
 * housekeeping only, since every check compares [until] with the time itself.
 */
@Document
class UploadBan(
    /** The banned key, from [ClientKey]; one ban per key. */
    @Indexed(unique = true)
    val clientKey: String,
    /** When the ban ends, and so when its document expires. */
    @Indexed(expireAfter = "0s")
    val until: Instant
) {
    /** The document id, assigned by MongoDB. */
    @MongoId(FieldType.STRING)
    var id: String? = null
        private set
}
