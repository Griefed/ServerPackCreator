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
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetAddress

/**
 * What one entry of the address lists may say: a single IPv4 or IPv6 address, or a CIDR range of either. Nothing is
 * resolved through DNS, and an entry is read strictly enough that a typo is never taken for some other range.
 */
class AddressRangeTest {

    private fun range(entry: String): AddressRange =
        checkNotNull(AddressRange.parse(entry)) { "'$entry' was not read as an address or a range" }

    private fun address(literal: String): InetAddress = InetAddress.ofLiteral(literal)

    @Test
    fun aSingleAddressMatchesItselfAndNothingElse() {
        val ipv4 = range("172.9.0.1")
        assertTrue(ipv4.contains(address("172.9.0.1")))
        assertFalse(ipv4.contains(address("172.9.0.2")))
        assertEquals(32, ipv4.prefixLength)

        val ipv6 = range("2001:db8::1")
        assertTrue(ipv6.contains(address("2001:db8::1")))
        assertFalse(ipv6.contains(address("2001:db8::2")), "a single IPv6 address matched a neighbour in its /64")
        assertEquals(128, ipv6.prefixLength)
    }

    @Test
    fun aCidrRangeMatchesEveryAddressInsideItAndNoneOutside() {
        val segment = range("10.8.0.0/16")
        for (inside in listOf("10.8.0.0", "10.8.0.1", "10.8.255.255")) {
            assertTrue(segment.contains(address(inside)), inside)
        }
        for (outside in listOf("10.7.255.255", "10.9.0.0", "11.8.0.1")) {
            assertFalse(segment.contains(address(outside)), outside)
        }
        assertEquals(16, segment.prefixLength)

        val notOnAByteBoundary = range("192.168.178.0/23")
        assertTrue(notOnAByteBoundary.contains(address("192.168.179.200")))
        assertFalse(notOnAByteBoundary.contains(address("192.168.180.1")))

        val ipv6 = range("2001:db8::/32")
        assertTrue(ipv6.contains(address("2001:db8:ffff:ffff::1")))
        assertFalse(ipv6.contains(address("2001:db9::1")))
    }

    @Test
    fun ipv4AndIpv6NeverMatchEachOther() {
        assertTrue(range("0.0.0.0/0").contains(address("203.0.113.7")))
        assertFalse(range("0.0.0.0/0").contains(address("2001:db8::1")))
        assertTrue(range("::/0").contains(address("2001:db8::1")))
        assertFalse(range("::/0").contains(address("203.0.113.7")))
    }

    @Test
    fun anIpv4MappedEntryIsTheIpv4AddressItCarries() {
        val mapped = range("::ffff:203.0.113.7")

        assertTrue(mapped.contains(address("203.0.113.7")))
        assertEquals(32, mapped.prefixLength)
    }

    @Test
    fun bitsPastThePrefixAreIgnoredAndSaidToBe() {
        val sloppy = range("10.8.1.0/16")

        assertTrue(sloppy.contains(address("10.8.200.1")), "the range was not read as 10.8.0.0/16")
        assertTrue(sloppy.hostBitsIgnored)
        assertFalse(range("10.8.0.0/16").hostBitsIgnored)
        assertFalse(range("172.9.0.1").hostBitsIgnored)
    }

    /**
     * The JDK reads `10.8` as `10.0.0.8`, so a shortened IPv4 address would quietly name another network: only the full
     * dotted form is an IPv4 entry. Vacuous against a stub that reads nothing; it pins what a parser must refuse.
     */
    @Test
    fun anythingButAnAddressOrARangeIsNoEntry() {
        for (entry in listOf(
            "", " ", "localhost", "example.com", "*", "10.0.0.1-10.0.0.9",
            "10.8", "10.8.0", "10", "10.8/16", "0x0a.0.0.1", "256.0.0.1", "1.2.3.4.5",
            "10.0.0.0/33", "2001:db8::/129", "::ffff:10.0.0.0/104", "10.0.0.0/", "/8", "10.0.0.0/8/9",
            "10.0.0.0/-1", "10.0.0.0/+8", "10.0.0.0/ 8", "10.0.0.0/eight", "2001:db8::g"
        )) {
            assertNull(AddressRange.parse(entry), "'$entry' was read as an entry")
        }
    }
}
