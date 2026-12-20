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
import org.springframework.beans.factory.annotation.Autowired
import de.griefed.serverpackcreator.app.web.Paging
import de.griefed.serverpackcreator.app.web.Rows
import de.griefed.serverpackcreator.app.web.Scroll
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.MongoOperations
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.stereotype.Service

/**
 * Records and reads the queue's progress events — the stream the SPA polls to show what is happening to an
 * upload. Append-only: an event is a record of a moment, never updated.
 */
@Service
class EventService @Autowired constructor(
    private val errorRepository: ErrorRepository,
    private val queueEventRepository: QueueEventRepository,
    private val mongoOperations: MongoOperations
) {

    /** Record one event against a modpack, and optionally a server pack, with the status and message to show. */
    fun submit(
        modPackId: String?,
        serverPackId: String?,
        status: ModPackStatus?,
        message: String,
        errors: List<String>? = null
    ) {
        val event = QueueEvent()
        event.modPackId = modPackId
        event.serverPackId = serverPackId
        event.status = status
        event.message = message
        if (!errors.isNullOrEmpty()) {
            for (error in errors) {
                event.errors.add(ErrorEntry(error))
            }
            for (i in event.errors.indices) {
                // One lookup, reused: the stored entry when this error is already known, a freshly
                // saved one otherwise.
                val stored = errorRepository.findByError(event.errors[i].error)
                event.errors[i] = stored.orElseGet { errorRepository.save(event.errors[i]) }
            }
        }
        queueEventRepository.save(event)
    }

    /** One window of every event. */
    fun loadPage(scroll: Scroll): Rows<QueueEvent> = Paging.read(mongoOperations, QueueEvent::class.java, null, scroll)

    /** One window of one modpack's events: the history of a single upload. */
    fun loadPageByModPackId(modPackId: String, scroll: Scroll): Rows<QueueEvent> =
        Paging.read(mongoOperations, QueueEvent::class.java, Criteria.where("modPackId").`is`(modPackId), scroll)

    /** One window of one server pack's events. */
    fun loadPageByServerPackId(serverPackId: String, scroll: Scroll): Rows<QueueEvent> =
        Paging.read(mongoOperations, QueueEvent::class.java, Criteria.where("serverPackId").`is`(serverPackId), scroll)

    /** One window of the events that reported a given status, for finding what failed. */
    fun loadPageByStatus(status: ModPackStatus, scroll: Scroll): Rows<QueueEvent> =
        Paging.read(mongoOperations, QueueEvent::class.java, Criteria.where("status").`is`(status), scroll)

    /** The order events are listed in. */
    companion object {
        /** Newest first, ties broken by id so that neighbouring pages neither overlap nor skip a row. */
        val ORDER: Sort = Sort.by(Sort.Direction.DESC, "timestamp").and(Sort.by(Sort.Direction.DESC, "id"))
    }
}