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

import java.net.InetAddress

/**
 * One entry of an address list: an address and how many of its leading bits another address must share to fall inside,
 * all of them for a single address, fewer for a CIDR range. IPv4 and IPv6 never match each other.
 */
class AddressRange private constructor(
    private val network: ByteArray,
    /** How many leading bits decide a match: 32 or 128 for a single address. */
    val prefixLength: Int,
    /** Whether the entry had bits set past its prefix, which are ignored. */
    val hostBitsIgnored: Boolean
) {

    /** Whether [address] lies inside this range. */
    fun contains(address: InetAddress): Boolean {
        val bytes = address.address
        return bytes.size == network.size && masked(bytes, prefixLength).contentEquals(network)
    }

    /** Equal to a range of the same addresses, however its entry was written. */
    override fun equals(other: Any?): Boolean =
        other is AddressRange && prefixLength == other.prefixLength && network.contentEquals(other.network)

    /** Hashes what [equals] compares. */
    override fun hashCode(): Int = 31 * network.contentHashCode() + prefixLength

    /** The range as its network address and prefix length, for a log line. */
    override fun toString(): String = "${InetAddress.getByAddress(network).hostAddress}/$prefixLength"

    /** Reading an entry. */
    companion object {
        /**
         * A full dotted IPv4 address. The JDK also reads shortened forms, `10.8` as `10.0.0.8`, which name another
         * network.
         */
        private val DOTTED_QUAD = Regex("""\d{1,3}(\.\d{1,3}){3}""")

        /** A prefix length: digits only, so neither a sign nor whitespace passes. */
        private val PREFIX_LENGTH = Regex("""\d{1,3}""")

        /**
         * [entry] as a range, or `null` when it is neither a full dotted IPv4 address nor an IPv6 address, either with
         * an optional `/prefix` that fits it. An IPv4-mapped IPv6 address is the IPv4 address it carries, and nothing
         * is resolved through DNS.
         */
        fun parse(entry: String): AddressRange? {
            val literal = entry.substringBefore('/')
            if (':' !in literal && !DOTTED_QUAD.matches(literal)) {
                return null
            }
            val address = try {
                InetAddress.ofLiteral(literal)
            } catch (_: IllegalArgumentException) {
                // Neither an IPv4 nor an IPv6 literal.
                return null
            }
            val bits = address.address.size * 8
            val prefixLength = if ('/' in entry) {
                val prefix = entry.substringAfter('/')
                if (!PREFIX_LENGTH.matches(prefix) || prefix.toInt() > bits) {
                    return null
                }
                prefix.toInt()
            } else {
                bits
            }
            val network = masked(address.address, prefixLength)
            return AddressRange(network, prefixLength, !network.contentEquals(address.address))
        }

        /** [bytes] with every bit past the first [prefixLength] cleared. */
        private fun masked(bytes: ByteArray, prefixLength: Int): ByteArray =
            ByteArray(bytes.size) { index ->
                val kept = (prefixLength - index * Byte.SIZE_BITS).coerceIn(0, Byte.SIZE_BITS)
                (bytes[index].toInt() and (0xff shl (Byte.SIZE_BITS - kept))).toByte()
            }
    }
}
