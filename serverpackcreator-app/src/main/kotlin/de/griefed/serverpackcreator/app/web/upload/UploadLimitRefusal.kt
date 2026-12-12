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

import de.griefed.serverpackcreator.app.web.modpack.ModPackStatus
import de.griefed.serverpackcreator.app.web.modpack.UploadRejection
import de.griefed.serverpackcreator.app.web.modpack.ZipResponse
import org.springframework.http.HttpStatus
import java.time.Instant

/** The answers [UploadLimitFilter] refuses an upload with. */
object UploadLimitRefusal {

    /** The status of an upload over the limit. */
    val OVER_LIMIT_STATUS: HttpStatus = HttpStatus.TOO_MANY_REQUESTS

    /** The status of an upload refused because the limit could not be checked. */
    val UNAVAILABLE_STATUS: HttpStatus = HttpStatus.SERVICE_UNAVAILABLE

    /** The status of an upload from a banned address. */
    val BANNED_STATUS: HttpStatus = HttpStatus.FORBIDDEN

    /** The status of an upload from a blacklisted address. */
    val BLACKLISTED_STATUS: HttpStatus = HttpStatus.FORBIDDEN

    /** How long a client waits before retrying an upload whose limit could not be checked. */
    const val UNAVAILABLE_RETRY_AFTER_SECONDS = 60L

    /** The body of an upload over the limit of [hourlyLimit], which may be retried in [retryAfterSeconds]. */
    fun overLimit(hourlyLimit: Int, retryAfterSeconds: Long): ZipResponse {
        val minutes = (retryAfterSeconds + 59) / 60
        return ZipResponse(
            message = "Upload limit reached: one address may upload $hourlyLimit " +
                    "${plural(hourlyLimit.toLong(), "modpack")} per hour. " +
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

    /** The body of an upload from an address banned until [until], which may be retried in [retryAfterSeconds]. */
    fun banned(until: Instant, retryAfterSeconds: Long): ZipResponse = ZipResponse(
        message = "Uploads from this address are paused until $until, after an earlier upload was discarded on " +
                "security grounds.",
        success = false,
        modPackId = null,
        runConfigId = null,
        serverPackId = null,
        status = ModPackStatus.ERROR,
        rejection = UploadRejection.BANNED,
        retryAfterSeconds = retryAfterSeconds,
        bannedUntil = until.toString()
    )

    /** The body of an upload from a blacklisted address: no time to retry and no end, since neither would change it. */
    fun blacklisted(): ZipResponse = ZipResponse(
        message = "Uploads from this address are not accepted.",
        success = false,
        modPackId = null,
        runConfigId = null,
        serverPackId = null,
        status = ModPackStatus.ERROR,
        rejection = UploadRejection.BLACKLISTED
    )

    /** The body of an upload refused because the limit could not be checked. */
    fun unavailable(): ZipResponse = ZipResponse(
        message = "ServerPackCreator cannot check its upload limit right now. Try again in a minute.",
        success = false,
        modPackId = null,
        runConfigId = null,
        serverPackId = null,
        status = ModPackStatus.ERROR
    )

    private fun plural(count: Long, word: String) = if (count == 1L) word else "${word}s"
}
