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

/**
 * How many more uploads an address may make right now, as [HourlyLimiter] counts them, and whether a ban or the
 * blacklist stops it altogether. Reading it uses none of them; the upload page asks for it before it enables its upload
 * control.
 */
data class UploadAllowance(
    /** Whether uploads are limited at all; every other field is `null` while they are not. */
    val enabled: Boolean,
    /** How many uploads one address may make in any trailing hour. */
    val limit: Int?,
    /** How many more uploads the address may make now. */
    val remaining: Int?,
    /** When the next of the address's counted uploads stops counting, as an ISO-8601 instant; `null` while none counts. */
    val resetsAt: String?,
    /** Seconds until the address's next upload would be admitted, while none would be now. */
    val retryAfterSeconds: Long?,
    /** Whether the address is banned after an earlier threat. */
    val banned: Boolean = false,
    /** When the address's ban ends, as an ISO-8601 instant, while it is banned. */
    val bannedUntil: String? = null,
    /** Whether the address is on the blacklist, which refuses every API request from it for good. */
    val blacklisted: Boolean = false
)
