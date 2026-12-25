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
package de.griefed.serverpackcreator.app.gui.window.menu.edit

import de.griefed.serverpackcreator.api.utilities.common.FileUtilities
import de.griefed.serverpackcreator.app.gui.window.configs.ConfigEditor
import de.griefed.serverpackcreator.app.gui.window.configs.TabbedConfigsTab
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Pins that "open modpack" does nothing for an editor whose modpack directory is empty, rather than opening the
 * working directory, which is what Java 25 reads `File("")` as.
 */
internal class OpenModpackItemTest {

    @BeforeEach
    fun interceptOpening() {
        mockkObject(FileUtilities.Companion)
        every { FileUtilities.openFolder(any<File>()) } returns Unit
        every { FileUtilities.openFile(any<File>()) } returns Unit
    }

    @AfterEach
    fun restoreOpening() = unmockkObject(FileUtilities.Companion)

    private fun itemOverEditorWith(modpackDirectory: String): OpenModpackItem {
        val editor = mockk<ConfigEditor>()
        every { editor.getModpackDirectory() } returns modpackDirectory
        val tab = mockk<TabbedConfigsTab>()
        every { tab.selectedEditor } returns editor
        return OpenModpackItem(tab)
    }

    @Test
    fun anEmptyModpackDirectoryOpensNothing() {
        itemOverEditorWith("").doClick(0)

        verify(exactly = 0) { FileUtilities.openFolder(any<File>()) }
        verify(exactly = 0) { FileUtilities.openFile(any<File>()) }
    }

    @Test
    fun anExistingModpackDirectoryIsOpened() {
        val directory = File("build").absoluteFile

        itemOverEditorWith(directory.path).doClick(0)

        verify(exactly = 1) { FileUtilities.openFolder(directory) }
    }
}
