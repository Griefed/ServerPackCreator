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
package de.griefed.serverpackcreator.app.gui

import de.griefed.serverpackcreator.api.ApiProperties
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.awt.Font
import javax.swing.plaf.FontUIResource

/** The GUI font's family is a stored setting: what was chosen is what the next start reads. */
class GuiPropsFontTest {

    private val stored = mutableMapOf<String, String>()
    private val apiProperties = mockk<ApiProperties> {
        every { retrieveCustomProperty(any()) } answers { stored[firstArg()] }
        every { storeCustomProperty(any(), any()) } answers { secondArg<String>().also { stored[firstArg()] = it } }
    }

    @Test
    fun theStoredFamilyIsTheFamilyTheFontReports() {
        GuiProps(apiProperties).storeGuiProperty("font.family", "Serif")

        assertEquals("Serif", GuiProps(apiProperties).font.family)
    }

    @Test
    fun aChosenFamilySurvivesIntoTheNextStart() {
        val first = GuiProps(apiProperties)
        first.font = FontUIResource("Monospaced", Font.PLAIN, 12)

        assertEquals("Monospaced", GuiProps(apiProperties).font.family)
    }

    @Test
    fun withNothingStoredTheFontIsTheDefaultFamily() {
        assertEquals(Font(GuiProps.DEFAULT_FONT_FAMILY, Font.PLAIN, 12).family, GuiProps(apiProperties).font.family)
    }

    @Test
    fun aBlankStoredFamilyIsTheDefaultFamily() {
        stored["gui.font.family"] = "  "

        assertEquals(GuiProps.DEFAULT_FONT_FAMILY, GuiProps(apiProperties).fontFamily)
    }

    @Test
    fun aFamilyThisSystemLacksIsStillReportedByTheNameStored() {
        // The font itself falls back to Dialog for it, so the settings editor compares against the name, or it would
        // report an unsaved change for a family nobody touched.
        GuiProps(apiProperties).storeGuiProperty("font.family", "A Family No System Has")

        assertEquals("A Family No System Has", GuiProps(apiProperties).fontFamily)
    }

    @Test
    fun aChosenFamilyIsStoredByItsNameNotByWhatItResolvedTo() {
        val first = GuiProps(apiProperties)
        first.font = FontUIResource("A Family No System Has", Font.PLAIN, 12)

        assertEquals("A Family No System Has", GuiProps(apiProperties).fontFamily)
    }
}
