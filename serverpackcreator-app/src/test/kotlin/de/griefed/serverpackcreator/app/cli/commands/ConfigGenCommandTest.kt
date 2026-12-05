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
package de.griefed.serverpackcreator.app.cli.commands

import de.griefed.serverpackcreator.api.ApiWrapper
import de.griefed.serverpackcreator.app.cli.ConsolePrompt
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import java.io.File
import java.util.Optional

/** Pins which modpack directories `cgen` derives a configuration from. */
internal class ConfigGenCommandTest {

    /**
     * An empty path names no modpack, so `-cgen ""` writes no configuration. On Java 25 `File("")` is the working
     * directory, which `isDirectory` accepts, so the emptiness is what decides.
     */
    @Test
    fun anEmptyModpackDirectoryGeneratesNoConfiguration() {
        val apiWrapper = mockk<ApiWrapper>()
        val command = ConfigGenCommand(apiWrapper, mockk<ConsolePrompt>())

        Assertions.assertFalse(command.generateConfFromModpack(Optional.of(File(""))))
        verify(exactly = 0) { apiWrapper.configurationHandler }
    }
}
