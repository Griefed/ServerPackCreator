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

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pins the quarantine's room: the bytes already waiting count against the budget, the incoming upload counts against
 * the free-space floor, an unreadable disk admits nothing, and no budget with no floor admits everything.
 */
internal class QuarantineRoomTest {
    @TempDir
    lateinit var directory: Path

    private val names = AtomicInteger()

    /** A file of [bytes] waiting in the quarantine. */
    private fun waiting(bytes: Int) {
        Files.write(directory.resolve("waiting-${names.incrementAndGet()}"), ByteArray(bytes))
    }

    /** Without a budget and without a floor, anything fits. */
    @Test
    fun withNoBudgetAndNoFloorEverythingIsAdmitted() {
        val room = QuarantineRoom(directory, 0, 0) { Long.MAX_VALUE }

        assertTrue(room.admits(5_000_000_000L))
    }

    /** The budget counts the bytes already waiting, not just the incoming upload. */
    @Test
    fun theBudgetCountsWhatAlreadyWaits() {
        waiting(600)
        val room = QuarantineRoom(directory, 1000, 0) { Long.MAX_VALUE }

        assertTrue(room.admits(400), "400 more bytes fit next to the 600 already waiting")
        assertEquals(false, room.admits(401), "401 more bytes would pass the budget of 1000")
    }

    /** The floor counts the incoming upload, so it must stay clear of it. */
    @Test
    fun theFloorCountsTheIncomingUpload() {
        val room = QuarantineRoom(directory, 0, 5_000) { 10_000L }

        assertTrue(room.admits(5_000), "Exactly the floor may stay free once the upload has landed")
        assertEquals(false, room.admits(5_001), "One byte under the floor is no room")
    }

    /** A disk whose free space cannot be read admits nothing. */
    @Test
    fun aDiskWhoseFreeSpaceCannotBeReadAdmitsNothing() {
        val room = QuarantineRoom(directory, 0, 0) { throw IOException("no store") }

        assertEquals(false, room.admits(1))
    }

    /** The real disk is asked when no reader is given. */
    @Test
    fun theRealDiskIsAskedByDefault() {
        assertTrue(QuarantineRoom(directory, 0, 0).admits(1), "A temp dir has a byte free")
    }
}
