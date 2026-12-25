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

import de.griefed.serverpackcreator.app.web.PagedList
import de.griefed.serverpackcreator.app.web.Paging
import de.griefed.serverpackcreator.app.web.modpack.ModPackStatus
import jakarta.servlet.http.HttpServletRequest
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*

/** Read-only access to the queue's progress events — the stream the SPA polls while an upload is processed. */
@Suppress("unused")
@RestController
@CrossOrigin(origins = ["*"], exposedHeaders = [Paging.TOTAL_COUNT_HEADER, Paging.LINK_HEADER])
@RequestMapping("/api/v2/events")
class EventController @Autowired constructor(private val eventService: EventService) {

    /** One page of every event, newest first; [Paging] explains the parameters, the 400s and the headers. */
    @PagedList
    @GetMapping("/all", produces = ["application/json"])
    @ResponseBody
    fun getEvents(
        @RequestParam(required = false) after: String?,
        @RequestParam(defaultValue = Paging.DEFAULT_SIZE_TEXT) size: Int,
        request: HttpServletRequest
    ): ResponseEntity<List<QueueEvent>> =
        Paging.answer(eventService.loadPage(Paging.request(request, after, size, EventService.ORDER)), request)

    /** The pages of [getEvents], under the name the paginated route always had. */
    @PagedList
    @GetMapping("/allpaginated", produces = ["application/json"])
    @ResponseBody
    fun getAllEventsPaginated(
        @RequestParam(required = false) after: String?,
        @RequestParam(defaultValue = Paging.DEFAULT_SIZE_TEXT) size: Int,
        request: HttpServletRequest
    ): ResponseEntity<List<QueueEvent>> = getEvents(after, size, request)

    /** One page of one modpack's events: the history of a single upload. */
    @PagedList
    @GetMapping("/modpack/{id:[0-9a-zA-Z]+}", produces = ["application/json"])
    @ResponseBody
    fun getModPackEvents(
        @PathVariable id: String,
        @RequestParam(required = false) after: String?,
        @RequestParam(defaultValue = Paging.DEFAULT_SIZE_TEXT) size: Int,
        request: HttpServletRequest
    ): ResponseEntity<List<QueueEvent>> =
        Paging.answer(eventService.loadPageByModPackId(id, Paging.request(request, after, size, EventService.ORDER)), request)

    /** One page of one server pack's events. */
    @PagedList
    @GetMapping("/serverpack/{id:[0-9a-zA-Z]+}", produces = ["application/json"])
    @ResponseBody
    fun getServerPackEvents(
        @PathVariable id: String,
        @RequestParam(required = false) after: String?,
        @RequestParam(defaultValue = Paging.DEFAULT_SIZE_TEXT) size: Int,
        request: HttpServletRequest
    ): ResponseEntity<List<QueueEvent>> =
        Paging.answer(eventService.loadPageByServerPackId(id, Paging.request(request, after, size, EventService.ORDER)), request)

    /** One page of the events that reported a given status, for finding what failed. */
    @PagedList
    @GetMapping("/status/{status:[A-Z]+}", produces = ["application/json"])
    @ResponseBody
    fun getStatusEvents(
        @PathVariable status: ModPackStatus,
        @RequestParam(required = false) after: String?,
        @RequestParam(defaultValue = Paging.DEFAULT_SIZE_TEXT) size: Int,
        request: HttpServletRequest
    ): ResponseEntity<List<QueueEvent>> =
        Paging.answer(eventService.loadPageByStatus(status, Paging.request(request, after, size, EventService.ORDER)), request)
}