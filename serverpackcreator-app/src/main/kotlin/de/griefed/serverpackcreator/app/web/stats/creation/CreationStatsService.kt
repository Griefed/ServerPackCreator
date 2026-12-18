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

import de.griefed.serverpackcreator.app.web.modpack.ModPackService
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackService
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service

/** Counts of packs created per day, for the dashboard's creation charts. */
@Service
class CreationStatsService @Autowired constructor(
    private val serverPackService: ServerPackService,
    private val modpackService: ModPackService
) {

    /** Modpacks created per day. */
    fun getModpackTimeStamps(): List<AmountPerDate> =
        AmountPerDate.perDay(modpackService.getModpacks().map { pack -> pack.dateCreated })

    /** Server packs created per day. */
    fun getServerPackTimeStamps(): List<AmountPerDate> =
        AmountPerDate.perDay(serverPackService.getServerPacks().map { pack -> pack.dateCreated })
}