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
import java.time.temporal.ChronoUnit

/**
 * Upload bans: an address that uploaded a threat may not upload again for [DURATION]. Switched off, nothing creates or
 * enforces a ban, whatever the store holds.
 */
class UploadBans(
    /** Whether bans are created and enforced. */
    val enabled: Boolean,
    private val store: UploadBanStore,
    private val clock: Clock,
    @Suppress("unused") private val addresses: AddressLists = AddressLists.NONE
) {

    /** STUB: whether [remoteAddress] is on the whitelist. */
    @Suppress("UNUSED_PARAMETER")
    fun whitelisted(remoteAddress: String): Boolean = false

    /** STUB: whether [remoteAddress] is on the blacklist. */
    @Suppress("UNUSED_PARAMETER")
    fun blacklisted(remoteAddress: String): Boolean = false

    /** When [clientKey]'s ban ends, while it is banned; `null` otherwise, and always while bans are off. */
    fun bannedUntil(clientKey: String): Instant? = if (enabled) store.bannedUntil(clientKey, now()) else null

    /** Bans [clientKey] for [DURATION] and returns when the ban ends; `null`, and nothing stored, while bans are off. */
    fun ban(clientKey: String): Instant? {
        if (!enabled) {
            return null
        }
        val until = now().plus(DURATION)
        store.ban(clientKey, until)
        return until
    }

    /** Whole seconds from now until [instant], rounded up so a client never retries early, and never less than one. */
    fun secondsUntil(instant: Instant): Long = wholeSecondsRoundedUp(Duration.between(now(), instant))

    /** The current instant to the millisecond, the precision MongoDB keeps. */
    private fun now(): Instant = clock.instant().truncatedTo(ChronoUnit.MILLIS)

    /** How long a ban lasts. */
    companion object {
        /** A named constant rather than a property: long enough to stop a second attempt, short enough to forgive. */
        val DURATION: Duration = Duration.ofHours(24)
    }
}
