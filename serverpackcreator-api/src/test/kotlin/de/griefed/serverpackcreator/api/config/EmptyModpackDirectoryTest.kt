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
package de.griefed.serverpackcreator.api.config

import de.griefed.serverpackcreator.api.ApiWrapper
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Path

/**
 * Pins that an empty modpack directory names nothing.
 *
 * On Java 25 `File("")` is the working directory, so a setting of `""` meaning "not set" would otherwise be read as
 * the directory the process runs in, which for these tests is this module.
 */
internal class EmptyModpackDirectoryTest {

    private val configurationHandler =
        ApiWrapper.api(File("build/resources/test/serverpackcreator.properties")).configurationHandler

    @Test
    fun suggestInclusionsOfAnEmptyPathSuggestsNothing() {
        Assertions.assertTrue(
            configurationHandler.suggestInclusions("").isEmpty(),
            "the working directory was listed as a modpack"
        )
    }

    @Test
    fun anEmptyModpackDirectoryGathersNoProjectInformation() {
        val packConfig = PackConfig()
        packConfig.name = "not touched"
        Assertions.assertEquals("", packConfig.modpackDir)

        configurationHandler.checkForProjectInformation(packConfig)

        Assertions.assertEquals("not touched", packConfig.name, "the working directory was read as a modpack")
        Assertions.assertNull(packConfig.projectID)
        Assertions.assertNull(packConfig.versionID)
    }

    @Test
    fun anEmptyModpackDirectoryIsNotScanned() {
        val packConfig = PackConfig()
        val scanned = mutableListOf<Path>()
        val configCheck = ConfigCheck()
        Assertions.assertEquals("", packConfig.modpackDir)

        configurationHandler.scanModpackForInfections(packConfig, configCheck) { path ->
            scanned.add(path)
            emptyList()
        }

        Assertions.assertTrue(scanned.isEmpty(), "the working directory was scanned: ${scanned.map { it.toAbsolutePath() }}")
        Assertions.assertTrue(configCheck.otherErrors.isEmpty())
    }
}
