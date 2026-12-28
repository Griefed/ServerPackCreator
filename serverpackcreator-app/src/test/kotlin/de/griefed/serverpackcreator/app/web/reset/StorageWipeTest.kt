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

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.writeText

/**
 * [StorageWipe] empties a storage directory and refuses every directory that could stand for more than that: a delete-
 * everything feature is where a misconfigured path becomes `rm -rf`. Each refusal leaves the directory's contents in
 * place, and each test checks the contents survived rather than only that a refusal was reported.
 */
class StorageWipeTest {

    @TempDir
    lateinit var tempDir: Path

    /** ServerPackCreator's home, the data root every storage directory must lie strictly inside. */
    private lateinit var home: Path

    /** Stands in for the user's home, so no test depends on, or risks, the real one. */
    private lateinit var userHome: Path

    @BeforeEach
    fun layout() {
        home = tempDir.resolve("spc-home").createDirectories()
        userHome = tempDir.resolve("user-home").createDirectories()
    }

    private fun wipe(directory: Path, users: Path = userHome) = StorageWipe(users).wipe(directory, home)

    @Test
    fun everythingInsideTheDirectoryGoesAndTheDirectoryStays() {
        val modpacks = home.resolve("modpacks").createDirectories()
        modpacks.resolve("0123456789abcdef01234567.zip").writeText("archive")
        modpacks.resolve("0123456789abcdef01234567/mods").createDirectories().resolve("a.jar").writeText("jar")

        val result = wipe(modpacks)

        assertTrue(result.complete, "$result")
        assertEquals(2, result.removed)
        assertTrue(modpacks.isDirectory(), "the directory itself must stay: the services write into it")
        assertEquals(emptyList<Path>(), modpacks.listDirectoryEntries())
    }

    @Test
    fun aLinkInsideIsRemovedAsALinkAndWhatItPointsAtSurvives() {
        val precious = tempDir.resolve("precious").createDirectories()
        precious.resolve("keep.txt").writeText("keep")
        val modpacks = home.resolve("modpacks").createDirectories()
        Files.createSymbolicLink(modpacks.resolve("to-a-directory"), precious)
        Files.createSymbolicLink(modpacks.resolve("to-a-file"), precious.resolve("keep.txt"))

        val result = wipe(modpacks)

        assertTrue(result.complete, "$result")
        assertEquals(emptyList<Path>(), modpacks.listDirectoryEntries())
        assertTrue(precious.resolve("keep.txt").exists(), "a link was followed and its target deleted")
    }

    @Test
    fun aStorageDirectoryThatIsALinkIsRefused() {
        val elsewhere = tempDir.resolve("elsewhere").createDirectories()
        elsewhere.resolve("data.zip").writeText("data")
        val link = Files.createSymbolicLink(home.resolve("server-packs"), elsewhere)

        val result = wipe(link)

        assertNotNull(result.refusal)
        assertFalse(result.complete)
        assertTrue(elsewhere.resolve("data.zip").exists())
    }

    @Test
    fun aStorageDirectoryOutsideTheHomeIsRefused() {
        val outside = tempDir.resolve("server-packs-elsewhere").createDirectories()
        outside.resolve("pack.zip").writeText("pack")

        val result = wipe(outside)

        assertNotNull(result.refusal)
        assertTrue(outside.resolve("pack.zip").exists())
    }

    @Test
    fun theHomeItselfIsRefused() {
        home.resolve("serverpackcreator.properties").writeText("keep")

        val result = wipe(home)

        assertNotNull(result.refusal, "emptying the home would take the manifests, the caches and the settings with it")
        assertTrue(home.resolve("serverpackcreator.properties").exists())
    }

    @Test
    fun aPathThatClimbsOutOfTheHomeIsJudgedWhereItLeads() {
        home.resolve("modpacks").createDirectories()
        tempDir.resolve("sibling.txt").writeText("keep")

        val result = wipe(home.resolve("modpacks/../.."))

        assertNotNull(result.refusal)
        assertTrue(tempDir.resolve("sibling.txt").exists())
    }

    @Test
    fun aDirectoryThatIsOrContainsTheUsersHomeIsRefused() {
        val users = home.resolve("users").createDirectories()
        val me = users.resolve("me").createDirectories()
        me.resolve("notes.txt").writeText("keep")

        val containing = wipe(users, me)
        val equal = wipe(me, me)

        assertNotNull(containing.refusal, "a directory holding the user's home was emptied")
        assertNotNull(equal.refusal, "the user's home was emptied")
        assertTrue(me.resolve("notes.txt").exists())
    }

    @Test
    fun anAbsentDirectoryHasNothingToWipe() {
        val result = wipe(home.resolve("server-packs"))

        assertTrue(result.complete, "$result")
        assertEquals(0, result.removed)
        assertNull(result.refusal)
    }

    @Test
    fun wipingAnEmptyDirectoryAgainCompletes() {
        val modpacks = home.resolve("modpacks").createDirectories()
        modpacks.resolve("a.zip").writeText("a")
        wipe(modpacks)

        val again = wipe(modpacks)

        assertTrue(again.complete, "$again")
        assertEquals(0, again.removed)
    }

    @Test
    fun anEntryThatCannotBeDeletedIsReportedAndTheRestStillGoes() {
        val modpacks = home.resolve("modpacks").createDirectories()
        val locked = modpacks.resolve("locked").createDirectories()
        locked.resolve("stuck.txt").writeText("stuck")
        modpacks.resolve("free.zip").writeText("free")
        Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("r-x------"))
        try {
            val result = wipe(modpacks)

            assertFalse(result.complete, "a reset that left files behind reported itself complete")
            assertTrue(result.failures.any { it.contains("stuck.txt") }, "${result.failures}")
            assertFalse(modpacks.resolve("free.zip").exists(), "one stuck entry stopped the rest from going")
        } finally {
            Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("rwx------"))
        }
    }
}
