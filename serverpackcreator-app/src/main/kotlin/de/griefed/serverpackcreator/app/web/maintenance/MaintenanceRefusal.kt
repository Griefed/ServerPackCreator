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
package de.griefed.serverpackcreator.app.web.maintenance

import de.griefed.serverpackcreator.app.web.modpack.ModPackStatus
import de.griefed.serverpackcreator.app.web.modpack.ZipResponse
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity

/**
 * What an upload or a generation request is answered with while maintenance runs: 503 with `Retry-After`, and a
 * [ZipResponse] the SPA reads the same way it reads every other refusal.
 */
object MaintenanceRefusal {
    /** How long a refused client is asked to wait before trying again. */
    const val RETRY_AFTER_SECONDS = 120L

    /** The status every refusal carries. */
    val STATUS: HttpStatus = HttpStatus.SERVICE_UNAVAILABLE

    /** The message the SPA shows for the refusal. */
    const val MESSAGE =
        "ServerPackCreator is resetting. Uploads and generation requests are paused; try again in a few minutes."

    /** A fresh response body, since [ZipResponse] is a plain class rather than a value. */
    fun body(): ZipResponse = ZipResponse(
        message = MESSAGE,
        success = false,
        modPackId = null,
        runConfigId = null,
        serverPackId = null,
        status = ModPackStatus.ERROR
    )

    /** The refusal as a controller answers it, for a request that reached a controller during maintenance. */
    fun entity(): ResponseEntity<ZipResponse> = ResponseEntity.status(STATUS)
        .header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS.toString())
        .contentType(MediaType.APPLICATION_JSON)
        .body(body())
}
