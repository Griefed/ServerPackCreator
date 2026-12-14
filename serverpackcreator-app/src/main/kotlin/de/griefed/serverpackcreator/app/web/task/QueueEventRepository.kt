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
package de.griefed.serverpackcreator.app.web.task

import de.griefed.serverpackcreator.app.web.modpack.ModPackStatus
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.mongodb.repository.MongoRepository
import org.springframework.stereotype.Repository

/** Stored queue events, filtered the three ways the SPA asks for them. */
@Repository
interface QueueEventRepository : MongoRepository<QueueEvent, String> {

    /** One page of one modpack's events. */
    fun findAllByModPackId(modPackId: String, pageable: Pageable): Page<QueueEvent>

    /** One page of one server pack's events. */
    fun findAllByServerPackId(serverPackId: String, pageable: Pageable): Page<QueueEvent>

    /** One page of the events that reported a given status. */
    fun findAllByStatus(status: ModPackStatus, pageable: Pageable): Page<QueueEvent>
}