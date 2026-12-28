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

/** The answers [AddressBanFilter] refuses a request with. */
object AddressRefusal {

    /** The status of a request from a banned address. */
    val BANNED_STATUS: HttpStatus = HttpStatus.FORBIDDEN

    /** The status of a request from a blacklisted address. */
    val BLACKLISTED_STATUS: HttpStatus = HttpStatus.FORBIDDEN

    /** The status of a request refused because its address's ban could not be checked. */
    val UNAVAILABLE_STATUS: HttpStatus = HttpStatus.SERVICE_UNAVAILABLE

    /** How long a client waits before retrying a request whose ban could not be checked. */
    const val UNAVAILABLE_RETRY_AFTER_SECONDS = 60L

    /** The body of a request from an address banned until [until], which may be retried in [retryAfterSeconds]. */
    fun banned(until: Instant, retryAfterSeconds: Long): ZipResponse = ZipResponse(
        message = "Requests from this address are refused until $until, after an upload from it was discarded on " +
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

    /** The body of a request from a blacklisted address: no time to retry and no end, since neither would change it. */
    fun blacklisted(): ZipResponse = ZipResponse(
        message = "Requests from this address are not accepted.",
        success = false,
        modPackId = null,
        runConfigId = null,
        serverPackId = null,
        status = ModPackStatus.ERROR,
        rejection = UploadRejection.BLACKLISTED
    )

    /** The body of a request refused because its address's ban could not be checked. */
    fun unavailable(): ZipResponse = ZipResponse(
        message = "ServerPackCreator cannot check this address right now. Try again in a minute.",
        success = false,
        modPackId = null,
        runConfigId = null,
        serverPackId = null,
        status = ModPackStatus.ERROR
    )
}
