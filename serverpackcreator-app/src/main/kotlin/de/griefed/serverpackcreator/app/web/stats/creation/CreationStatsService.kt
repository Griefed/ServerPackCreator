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
package de.griefed.serverpackcreator.app.web.stats.creation

import de.griefed.serverpackcreator.app.web.modpack.ModPack
import de.griefed.serverpackcreator.app.web.serverpack.ServerPack
import de.griefed.serverpackcreator.app.web.stats.DailyCounts
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.mongodb.core.MongoOperations
import org.springframework.stereotype.Service

/** Counts of packs created per day, for the dashboard's creation charts, counted in MongoDB. */
@Service
class CreationStatsService @Autowired constructor(private val mongoOperations: MongoOperations) {

    /** Modpacks created per day, newest day first. */
    fun getModpackTimeStamps(): List<AmountPerDate> = DailyCounts.of(mongoOperations, ModPack::class.java, COUNTED_BY)

    /** Server packs created per day, newest day first. */
    fun getServerPackTimeStamps(): List<AmountPerDate> = DailyCounts.of(mongoOperations, ServerPack::class.java, COUNTED_BY)

    /** The date field the creation statistics count by. */
    companion object {
        /** When a pack was created. */
        const val COUNTED_BY = "dateCreated"
    }
}
