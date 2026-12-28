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

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/**
 * The key an upload is counted under: the client's address as the servlet container resolved it, an IPv4-mapped IPv6
 * address read as the IPv4 address it carries, and any other IPv6 address reduced to its /64, the block one subscriber
 * is usually given. Nothing is resolved through DNS; a value that is not an address literal is counted under itself.
 */
object ClientKey {

    /** What a remote address that is empty is counted under. */
    private const val UNKNOWN = "unknown"

    /** The key [remoteAddress] is counted under. */
    fun of(remoteAddress: String): String =
        when (val address = addressOf(remoteAddress)) {
            null -> remoteAddress.trim().lowercase().ifEmpty { UNKNOWN }
            is Inet4Address -> address.hostAddress
            else -> slash64(address)
        }

    /** Whether [remoteAddress] is a loopback or private address: where a reverse proxy, rather than a user, connects from. */
    fun isLocal(remoteAddress: String): Boolean {
        val address = addressOf(remoteAddress) ?: return false
        return address.isLoopbackAddress || address.isAnyLocalAddress || address.isLinkLocalAddress ||
                address.isSiteLocalAddress || isUniqueLocal(address) || isSharedAddressSpace(address)
    }

    /**
     * The address [remoteAddress] spells, or `null` when it spells none: the one reading of a remote address that the
     * limit, the bans and the address lists share. Brackets and a zone are dropped first, as a forwarded header or a
     * link-local peer hands them over. An IPv4-mapped IPv6 literal parses as [Inet4Address].
     */
    internal fun addressOf(remoteAddress: String): InetAddress? {
        val literal = remoteAddress.trim().removeSurrounding("[", "]").substringBefore('%')
        return try {
            InetAddress.ofLiteral(literal)
        } catch (_: IllegalArgumentException) {
            // Not an address literal: counted under the value itself rather than resolved.
            null
        }
    }

    /**
     * [address]'s /64 in RFC 5952's form. The lower half is all zeros, so the longest run of zero groups, the one RFC
     * 5952 shortens to `::`, always ends the address.
     */
    private fun slash64(address: InetAddress): String {
        val bytes = address.address
        val groups = (0 until 4).map { group ->
            ((bytes[2 * group].toInt() and 0xff) shl 8) or (bytes[2 * group + 1].toInt() and 0xff)
        }
        return groups.dropLastWhile { it == 0 }.joinToString(":") { Integer.toHexString(it) } + "::/64"
    }

    /** IPv6 unique local addresses, `fc00::/7`, which [InetAddress.isSiteLocalAddress] does not cover. */
    private fun isUniqueLocal(address: InetAddress): Boolean =
        address is Inet6Address && (address.address[0].toInt() and 0xfe) == 0xfc

    /** The shared address space, `100.64.0.0/10`, which carrier-grade NAT and overlay networks hand out. */
    private fun isSharedAddressSpace(address: InetAddress): Boolean =
        address is Inet4Address && (address.address[0].toInt() and 0xff) == 100 &&
                (address.address[1].toInt() and 0xc0) == 0x40
}
