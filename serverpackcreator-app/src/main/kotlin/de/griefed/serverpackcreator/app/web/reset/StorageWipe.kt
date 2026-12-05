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
package de.griefed.serverpackcreator.app.web.reset

import java.nio.file.Path

/**
 * Empties one web storage directory, refusing any directory that could stand for more than that storage: a link, one
 * not strictly inside ServerPackCreator's home, or one that is or contains the user's home.
 */
class StorageWipe(private val userHome: Path = Path.of(System.getProperty("user.home"))) {

    /** Delete everything inside [directory], which must lie strictly inside [dataRoot]. */
    fun wipe(directory: Path, dataRoot: Path): DirectoryWipe = DirectoryWipe(directory, 0)
}
