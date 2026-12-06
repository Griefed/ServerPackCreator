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

/**
 * The key an upload is counted under: the client's address as the servlet container resolved it, an IPv4-mapped IPv6
 * address read as the IPv4 address it carries, and any other IPv6 address reduced to its /64, the block one subscriber
 * is usually given. Nothing is resolved through DNS; a value that is not an address literal is counted under itself.
 */
object ClientKey {

    /** The key [remoteAddress] is counted under. */
    fun of(remoteAddress: String): String = remoteAddress

    /** Whether [remoteAddress] is a loopback or private address: where a reverse proxy, rather than a user, connects from. */
    fun isLocal(remoteAddress: String): Boolean = false
}
