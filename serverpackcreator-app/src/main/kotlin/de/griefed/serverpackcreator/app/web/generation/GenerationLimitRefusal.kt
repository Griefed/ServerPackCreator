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
package de.griefed.serverpackcreator.app.web.generation

import de.griefed.serverpackcreator.app.web.modpack.ModPackStatus
import de.griefed.serverpackcreator.app.web.modpack.UploadRejection
import de.griefed.serverpackcreator.app.web.modpack.ZipResponse
import org.springframework.http.HttpStatus

/** The answers a generation request is refused with for the generation limit or a full queue. */
object GenerationLimitRefusal {

    /** The status of a request over the budget. */
    val OVER_LIMIT_STATUS: HttpStatus = HttpStatus.TOO_MANY_REQUESTS

    /** The status of a request refused because the queue is full, or because the budget could not be checked. */
    val UNAVAILABLE_STATUS: HttpStatus = HttpStatus.SERVICE_UNAVAILABLE

    /** How long a client waits before retrying a request refused for a full queue or an unchecked budget. */
    const val RETRY_AFTER_SECONDS = 60L

    /** What a request refused for a full queue is told. */
    const val QUEUE_FULL_MESSAGE =
        "The generation queue is full. Try again in a minute, once a server pack ahead of yours has been generated."

    /** The body of a request over the budget of [hourlyLimit], which may be retried in [retryAfterSeconds]. */
    fun overLimit(hourlyLimit: Int, retryAfterSeconds: Long): ZipResponse {
        val minutes = (retryAfterSeconds + 59) / 60
        return ZipResponse(
            message = "Generation limit reached: one address may request $hourlyLimit server pack " +
                    "${plural(hourlyLimit.toLong(), "generation")} per hour. " +
                    "Try again in $minutes ${plural(minutes, "minute")}.",
            success = false,
            modPackId = null,
            runConfigId = null,
            serverPackId = null,
            status = ModPackStatus.ERROR,
            rejection = UploadRejection.HOURLY_LIMIT,
            retryAfterSeconds = retryAfterSeconds
        )
    }

    /** The body of a request refused because the queue is full. */
    fun queueFull(): ZipResponse = ZipResponse(
        message = QUEUE_FULL_MESSAGE,
        success = false,
        modPackId = null,
        runConfigId = null,
        serverPackId = null,
        status = ModPackStatus.ERROR,
        rejection = UploadRejection.QUEUE_FULL,
        retryAfterSeconds = RETRY_AFTER_SECONDS
    )

    /** The body of a request refused because the budget could not be checked. */
    fun unavailable(): ZipResponse = ZipResponse(
        message = "ServerPackCreator cannot check its generation limit right now. Try again in a minute.",
        success = false,
        modPackId = null,
        runConfigId = null,
        serverPackId = null,
        status = ModPackStatus.ERROR
    )

    private fun plural(count: Long, word: String) = if (count == 1L) word else "${word}s"
}
