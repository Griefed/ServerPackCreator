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
package de.griefed.serverpackcreator.app.web.scan

import de.griefed.serverpackcreator.app.web.upload.UploadBanStore
import de.griefed.serverpackcreator.app.web.upload.UploadBans
import java.time.Clock
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/** Bans held in memory. */
internal class InMemoryBanStore : UploadBanStore {
    val bans: MutableMap<String, Instant> = ConcurrentHashMap()

    override fun bannedUntil(clientKey: String, now: Instant): Instant? = bans[clientKey]?.takeIf { it.isAfter(now) }

    override fun ban(clientKey: String, until: Instant) {
        bans[clientKey] = until
    }
}

/** A screening that stores every upload, for tests whose subject is not the scan. */
internal fun admittingScreening(): UploadScreening =
    UploadScreening({ ScanOutcome.Clean }, UploadBans(false, InMemoryBanStore(), Clock.systemUTC()), failOpen = false)
