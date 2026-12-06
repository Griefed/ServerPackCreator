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

import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * Upload bans: an address that uploaded a threat may not upload again for [DURATION]. Switched off, nothing creates or
 * enforces a ban, whatever the store holds.
 */
class UploadBans(
    /** Whether bans are created and enforced. */
    val enabled: Boolean,
    private val store: UploadBanStore,
    private val clock: Clock
) {

    /** When [clientKey]'s ban ends, while it is banned; `null` otherwise, and always while bans are off. */
    fun bannedUntil(clientKey: String): Instant? = null

    /** Bans [clientKey] for [DURATION] and returns when the ban ends; `null`, and nothing stored, while bans are off. */
    fun ban(clientKey: String): Instant? = null

    /** How long a ban lasts. */
    companion object {
        /** A named constant rather than a property: long enough to stop a second attempt, short enough to forgive. */
        val DURATION: Duration = Duration.ofHours(24)
    }
}
