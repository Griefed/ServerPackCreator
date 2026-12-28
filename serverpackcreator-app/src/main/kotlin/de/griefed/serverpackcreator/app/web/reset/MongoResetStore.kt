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
package de.griefed.serverpackcreator.app.web.reset

import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.gridfs.GridFsTemplate
import org.springframework.stereotype.Component

/**
 * [ResetStore] over MongoDB. Removes documents rather than dropping collections: `DeclaredIndexCreator` creates the
 * declared indexes only at startup, so a dropped collection would come back without them until the next restart.
 */
@Component
class MongoResetStore(
    private val mongoTemplate: MongoTemplate,
    private val gridFsTemplate: GridFsTemplate
) : ResetStore {

    override fun wipe(documents: List<Class<*>>): DatabaseWipe {
        val removed = LinkedHashMap<String, Long>()
        for (type in documents) {
            removed[mongoTemplate.getCollectionName(type)] = mongoTemplate.remove(Query(), type).deletedCount
        }
        val gridFsFiles = gridFsTemplate.find(Query()).count().toLong()
        gridFsTemplate.delete(Query())
        return DatabaseWipe(removed, gridFsFiles)
    }
}
