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
package de.griefed.serverpackcreator.app.gui.window.settings

import com.formdev.flatlaf.intellijthemes.FlatDarkPurpleIJTheme
import com.formdev.flatlaf.intellijthemes.materialthemeuilite.FlatMTMaterialDarkerIJTheme
import de.griefed.serverpackcreator.api.ApiProperties
import de.griefed.serverpackcreator.app.gui.GuiProps
import de.griefed.serverpackcreator.app.gui.themes.ThemeInfo
import de.griefed.serverpackcreator.app.gui.themes.ThemeManager
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.awt.Font
import javax.swing.JComboBox
import javax.swing.SwingUtilities
import javax.swing.UIManager

/** The GUI settings editor shows, compares and saves the font family by the name stored. */
class GuiSettingsFontFamilyTest {

    private val stored = mutableMapOf<String, String>()
    private val apiProperties = mockk<ApiProperties> {
        every { retrieveCustomProperty(any()) } answers { stored[firstArg()] }
        every { storeCustomProperty(any(), any()) } answers { secondArg<String>().also { stored[firstArg()] = it } }
    }
    private val guiProps = GuiProps(apiProperties)
    private val theme = mockk<ThemeInfo> { every { name } returns FlatDarkPurpleIJTheme().name }
    private val themeManager = mockk<ThemeManager> {
        every { themes } returns mutableListOf(theme)
        every { getThemeInfo(any()) } returns theme
        every { setTheme(any()) } just runs
    }

    companion object {
        /** The GUI's components read the look-and-feel's defaults, which the application installs at startup. */
        @JvmStatic
        @BeforeAll
        fun installTheLookAndFeelTheApplicationStartsWith() = SwingUtilities.invokeAndWait { FlatMTMaterialDarkerIJTheme.setup() }

        private fun onTheEdt(block: () -> Unit) = SwingUtilities.invokeAndWait(block)
    }

    private fun editor() = GuiSettings(guiProps, {}, {}, themeManager)

    @Suppress("UNCHECKED_CAST")
    private fun GuiSettings.familyBox(): JComboBox<String> {
        val field = GuiSettings::class.java.getDeclaredField("fontFamilySetting")
        field.isAccessible = true
        return field.get(this) as JComboBox<String>
    }

    @Test
    fun aStoredFamilyThisSystemLacksIsSelectedAndIsNoUnsavedChange() {
        guiProps.storeGuiProperty("font.family", "A Family No System Has")
        onTheEdt {
            val settings = editor()

            assertEquals("A Family No System Has", settings.familyBox().selectedItem)
            assertFalse(settings.hasUnsavedChanges())
        }
    }

    @Test
    fun pickingAnotherFamilyIsAnUnsavedChangeUntilSaved() {
        onTheEdt {
            val settings = editor()
            assertFalse(settings.hasUnsavedChanges())

            settings.familyBox().selectedItem = "Monospaced"
            assertTrue(settings.hasUnsavedChanges())

            settings.saveSettings()
            settings.loadSettings()
            assertEquals("Monospaced", guiProps.fontFamily)
            assertEquals("Monospaced", (UIManager.get("defaultFont") as Font).family, "saving applies the family to the GUI")
            assertFalse(settings.hasUnsavedChanges())
        }
    }
}
