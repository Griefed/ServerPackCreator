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
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * [UploadBans] bars an address for a day from the moment it is banned, until exactly then and no longer, under the key
 * its uploads count against, and switched off neither creates a ban nor honours one the store still holds. A
 * whitelisted address is never banned and never held by a ban; a blacklisted one is refused for good, whatever the switch
 * says.
 */
class UploadBansTest {
    private val clock = MutableClock(on27th("12:00:00"))
    private val store = InMemoryBanStore()
    private val client = "203.0.113.7"

    private fun bans(enabled: Boolean = true, addresses: AddressLists = AddressLists.NONE) =
        UploadBans(enabled, store, clock, addresses)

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

    @Test
    fun anIpv6AddressIsBannedUnderTheSlash64ItsUploadsCountAgainst() {
        bans().ban("2001:db8:1:2::9")

        assertEquals(setOf("2001:db8:1:2::/64"), store.bans.keys)
        assertNotNull(bans().bannedUntil("2001:db8:1:2::77"), "another address in the same /64 is not held by the ban")
    }

    @Test
    fun aWhitelistedAddressIsNeverBannedNorHeldByABanTheStoreHolds() {
        val bans = bans(addresses = AddressLists.of(listOf("203.0.113.0/24"), emptyList()))

        assertTrue(bans.whitelisted(client))
        assertNull(bans.ban(client), "a whitelisted address was banned")
        assertEquals(emptyMap<String, Any>(), store.bans.toMap())

        store.ban(client, on27th("18:00:00"))
        assertNull(bans.bannedUntil(client), "a ban held a whitelisted address")
        assertFalse(bans.whitelisted("198.51.100.1"))
    }

    @Test
    fun aWhitelistedIpv6AddressIsExemptWhileItsNeighboursInTheSlash64AreNot() {
        val bans = bans(addresses = AddressLists.of(listOf("2001:db8:1:2::9"), emptyList()))

        bans.ban("2001:db8:1:2::77")

        assertNull(bans.bannedUntil("2001:db8:1:2::9"), "the whitelisted address was held by its neighbour's ban")
        assertNotNull(bans.bannedUntil("2001:db8:1:2::78"))
    }

    @Test
    fun theBlacklistHoldsWhetherBansAreOnOrOff() {
        for (enabled in listOf(true, false)) {
            val bans = bans(enabled, AddressLists.of(emptyList(), listOf("80.234.0.0/16")))

            assertTrue(bans.blacklisted("80.234.1.2"), "bans ${if (enabled) "on" else "off"}")
            assertFalse(bans.blacklisted(client))
        }
    }
}
