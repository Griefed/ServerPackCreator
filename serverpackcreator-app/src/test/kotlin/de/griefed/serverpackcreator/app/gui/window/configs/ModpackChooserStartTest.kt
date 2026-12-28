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
package de.griefed.serverpackcreator.app.gui.window.configs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * Where the modpack chooser opens: the directory it was last closed in, the configured modpack directory, the directory
 * holding a configured modpack archive, or the chooser's default.
 */
internal class ModpackChooserStartTest {

    @TempDir
    lateinit var tempDir: File

    @Test
    fun theDirectoryTheChooserWasLastClosedInComesFirst() {
        assertEquals(File("/remembered"), ConfigEditor.modpackChooserStart("/remembered", tempDir.path))
    }

    /** An empty setting names nothing: on Java 25 `File("")` is the working directory, which `isDirectory` accepts. */
    @Test
    fun anEmptySettingOpensTheDefault() {
        assertNull(ConfigEditor.modpackChooserStart(null, ""))
    }

    @Test
    fun aConfiguredDirectoryOpensItself() {
        assertEquals(tempDir, ConfigEditor.modpackChooserStart(null, tempDir.path))
    }

    @Test
    fun aConfiguredArchiveOpensTheDirectoryHoldingIt() {
        val archive = File(tempDir, "pack.zip").apply { writeText("zip") }

        assertEquals(tempDir.absoluteFile, ConfigEditor.modpackChooserStart(null, archive.path)?.absoluteFile)
    }

    /**
     * A bare archive name, which has no parent in its path, opens the directory it is in, the working directory. A bare
     * name is the one case `File.parent` answers `null` for, so the file double stands in for an archive there.
     */
    @Test
    fun aBareArchiveNameOpensTheWorkingDirectoryInsteadOfFailing() {
        val bareArchive = object : File("pack.zip") {
            override fun isFile() = true
            override fun isDirectory() = false
        }

        val start = ConfigEditor.modpackChooserStart(null, "pack.zip") { path -> if (path == "pack.zip") bareArchive else File(path) }

        assertEquals(File("").absoluteFile, start)
    }

    @Test
    fun aSettingNamingNothingOnDiskOpensTheDefault() {
        assertNull(ConfigEditor.modpackChooserStart(null, File(tempDir, "gone").path))
    }
}
