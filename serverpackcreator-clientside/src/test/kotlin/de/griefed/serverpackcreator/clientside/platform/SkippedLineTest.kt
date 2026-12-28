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
package de.griefed.serverpackcreator.clientside.platform

import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

internal class SkippedLineTest {

    /** Platform text reaches logs and reports, so a skipped line is one printable line whatever it was given. */
    @Test
    fun aSkippedLineIsOneLineOfPrintableText() {
        val skipped = SkippedLine.of(
            " 1.21\n", "published only for Paper\r\n## forged\tline, which \u001B[31mno\u0007 grind boots "
        )

        Assertions.assertEquals(
            SkippedLine("1.21", "published only for Paper ## forged line, which [31mno grind boots"), skipped
        )
    }
}
