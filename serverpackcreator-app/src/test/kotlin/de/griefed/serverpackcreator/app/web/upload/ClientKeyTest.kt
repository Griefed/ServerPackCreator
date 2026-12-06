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

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * What [ClientKey] counts an upload under, for every shape of address a servlet container or a forwarded header hands
 * over, and which addresses it takes for a proxy's.
 */
class ClientKeyTest {

    private fun assertKeys(expected: String, vararg remoteAddresses: String) {
        for (remoteAddress in remoteAddresses) {
            assertEquals(expected, ClientKey.of(remoteAddress), "the key for '$remoteAddress'")
        }
    }

    @Test
    fun anIpv4AddressIsItsOwnKey() {
        assertKeys("203.0.113.7", "203.0.113.7", " 203.0.113.7 ")
    }

    @Test
    fun anIpv4MappedIpv6AddressCountsAsTheIpv4AddressItCarries() {
        assertKeys("203.0.113.7", "::ffff:203.0.113.7", "0:0:0:0:0:ffff:cb00:7107", "[::ffff:203.0.113.7]")
    }

    @Test
    fun anyOtherIpv6AddressCountsAsItsSlash64() {
        assertKeys(
            "2001:db8:1:2::/64",
            "2001:db8:1:2:3:4:5:6", "2001:0DB8:0001:0002:aaaa:bbbb:cccc:dddd", "[2001:db8:1:2::9]"
        )
        assertKeys("2001:db8::/64", "2001:db8::1", "2001:db8:0:0:ffff::1")
        assertKeys("2001:0:0:1::/64", "2001:0:0:1::5")
        assertKeys("2001:db8:1::/64", "2001:db8:1::")
        assertKeys("::/64", "0:0:0:0:0:0:0:1", "::")
        assertKeys("fe80::/64", "fe80::1%eth0", "fe80:0:0:0:0:0:0:1%1", "[fe80::2%en0]")
    }

    @Test
    fun hostsInOneSlash64ShareAKeyAndNeighbouringBlocksDoNot() {
        assertEquals(ClientKey.of("2001:db8:1:2::1"), ClientKey.of("2001:db8:1:2:ffff:ffff:ffff:ffff"))
        assertNotEquals(ClientKey.of("2001:db8:1:2::1"), ClientKey.of("2001:db8:1:3::1"))
    }

    @Test
    fun aValueThatIsNotAnAddressIsCountedUnderItselfWithoutALookup() {
        // "localhost" would become 127.0.0.1 if anything resolved it.
        assertKeys("localhost", "localhost", "LOCALHOST")
        assertKeys("unknown", "unknown", "Unknown", "", "   ")
        assertKeys("1.2.3.4.5", "1.2.3.4.5")
    }

    @Test
    fun loopbackAndPrivateAddressesAreLocal() {
        for (remoteAddress in listOf(
            "127.0.0.1", "127.1.2.3", "10.0.0.2", "172.16.0.1", "172.31.255.255", "192.168.1.10", "169.254.3.4",
            "100.64.0.1", "100.127.255.255", "0:0:0:0:0:0:0:1", "::1", "fe80::1%eth0", "fd00::1", "fc00::1",
            "::ffff:10.0.0.2"
        )) {
            assertTrue(ClientKey.isLocal(remoteAddress), "'$remoteAddress' is where a proxy connects from")
        }
    }

    @Test
    fun publicAddressesAndValuesThatAreNotAddressesAreNotLocal() {
        for (remoteAddress in listOf(
            "203.0.113.7", "8.8.8.8", "172.32.0.1", "100.128.0.1", "2001:db8::1", "2606:4700::1111",
            "::ffff:203.0.113.7", "unknown", ""
        )) {
            assertFalse(ClientKey.isLocal(remoteAddress), "'$remoteAddress' is not a proxy's address")
        }
    }
}
