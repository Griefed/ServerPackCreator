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
package de.griefed.serverpackcreator.app.cli

import de.griefed.serverpackcreator.api.ApiWrapper
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.opentest4j.AssertionFailedError

/**
 * Pins that `feelingLucky` refuses an empty modpack directory instead of generating from the working directory,
 * which is what Java 25 reads `File("")` as.
 */
internal class FeelingLuckyEmptyPathTest {

    private val apiWrapper = mockk<ApiWrapper>().also {
        every { it.configurationHandler } throws AssertionFailedError("the working directory was read as a modpack")
    }

    @Test
    fun anEmptyModpackDirectoryIsRefused() {
        Assertions.assertFalse(InteractiveCommandLine.CliCommands(apiWrapper).feelingLucky("", null))
    }
}
