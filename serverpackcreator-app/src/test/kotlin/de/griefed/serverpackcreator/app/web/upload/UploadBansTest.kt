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

import de.griefed.serverpackcreator.app.web.scan.InMemoryBanStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * [UploadBans] bars an address for a day from the moment it is banned, until exactly then and no longer, and switched
 * off neither creates a ban nor honours one the store still holds.
 */
class UploadBansTest {
    private val clock = MutableClock(on27th("12:00:00"))
    private val store = InMemoryBanStore()
    private val client = "203.0.113.7"

    private fun bans(enabled: Boolean = true) = UploadBans(enabled, store, clock)

    @Test
    fun aBanLastsADayFromWhenItWasMadeAndEndsExactlyThen() {
        val bans = bans()

        assertEquals(on27th("12:00:00").plus(UploadBans.DURATION), bans.ban(client))

        clock.now = on27th("12:00:00").plus(UploadBans.DURATION).minusMillis(1)
        assertEquals(on27th("12:00:00").plus(UploadBans.DURATION), bans.bannedUntil(client))
        clock.now = on27th("12:00:00").plus(UploadBans.DURATION)
        assertNull(bans.bannedUntil(client), "a ban still counted at the instant it ends")
    }

    @Test
    fun aSecondBanRunsADayFromItself() {
        val bans = bans()
        bans.ban(client)
        clock.now = on27th("18:00:00")

        bans.ban(client)

        assertEquals(on27th("18:00:00").plus(UploadBans.DURATION), bans.bannedUntil(client))
    }

    @Test
    fun anotherAddressIsNotBanned() {
        val bans = bans()
        bans.ban(client)

        assertNull(bans.bannedUntil("198.51.100.1"))
    }

    // Vacuous against a stub that never bans; it pins that switching bans off means neither creating nor honouring one.
    @Test
    fun withBansOffNothingIsStoredAndNothingStoredIsHonoured() {
        assertNull(bans(enabled = false).ban(client))
        assertEquals(emptyMap<String, Any>(), store.bans.toMap())

        store.ban(client, on27th("18:00:00"))
        assertNull(bans(enabled = false).bannedUntil(client))
    }
}
