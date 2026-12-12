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

/** STUB: the whitelist and the blacklist of upload addresses. */
@Suppress("unused")
class AddressLists(
    private val whitelist: List<AddressRange>,
    private val blacklist: List<AddressRange>
) {

    /** Where an address stands on the two lists. */
    enum class Standing { WHITELISTED, BLACKLISTED, UNLISTED }

    /** STUB: where [remoteAddress] stands. */
    @Suppress("UNUSED_PARAMETER")
    fun standingOf(remoteAddress: String): Standing = Standing.UNLISTED

    /** STUB: construction. */
    companion object {
        /** No address on either list. */
        val NONE = AddressLists(emptyList(), emptyList())

        /** STUB: the lists [whitelist] and [blacklist] spell. */
        @Suppress("UNUSED_PARAMETER")
        fun of(whitelist: List<String>, blacklist: List<String>): AddressLists = NONE
    }
}
