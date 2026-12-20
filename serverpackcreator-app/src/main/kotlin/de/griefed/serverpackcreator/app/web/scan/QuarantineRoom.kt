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
package de.griefed.serverpackcreator.app.web.scan

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

/**
 * Decides whether one more upload may wait in [directory]: the files waiting there and the new one together stay within
 * [budgetBytes], when it is above 0, and [floorBytes] stay free on its disk once the new one has landed. Arrivals at the
 * same moment are decided apart, so each can pass the budget by its own size; the floor is what protects the disk. A disk
 * whose free space cannot be read admits nothing.
 */
class QuarantineRoom(
    private val directory: Path,
    private val budgetBytes: Long,
    private val floorBytes: Long,
    private val freeBytes: (Path) -> Long = { path -> Files.getFileStore(path).usableSpace }
) {

    /** Whether an upload of [incomingBytes] may land. */
    fun admits(incomingBytes: Long): Boolean {
        if (budgetBytes > 0 && waitingBytes() + incomingBytes > budgetBytes) {
            return false
        }
        val free = try {
            freeBytes(directory)
        } catch (_: IOException) {
            return false
        }
        return free - incomingBytes >= floorBytes
    }

    private fun waitingBytes(): Long = directory.toFile().listFiles()?.sumOf { waiting -> waiting.length() } ?: 0L
}
