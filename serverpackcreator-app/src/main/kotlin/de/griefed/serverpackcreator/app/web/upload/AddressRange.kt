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

/** STUB: one entry of an address list. */
@Suppress("unused")
class AddressRange private constructor(
    private val network: ByteArray,
    /** How many leading bits decide a match. */
    val prefixLength: Int,
    /** Whether the entry had bits set past its prefix, which are ignored. */
    val hostBitsIgnored: Boolean
) {

    /** STUB: whether [address] lies inside this range. */
    @Suppress("UNUSED_PARAMETER")
    fun contains(address: InetAddress): Boolean = false

    /** STUB: parsing. */
    companion object {
        /** STUB: [entry] as a range. */
        @Suppress("UNUSED_PARAMETER")
        fun parse(entry: String): AddressRange? = null
    }
}
