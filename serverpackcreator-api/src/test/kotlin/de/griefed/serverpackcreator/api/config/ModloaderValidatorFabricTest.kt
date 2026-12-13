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

import de.griefed.serverpackcreator.api.versionmeta.VersionMeta
import de.griefed.serverpackcreator.api.versionmeta.fabric.FabricMeta
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Whether a Fabric loader suits a Minecraft version is decided from the manifests the check already holds: the loader
 * list and Fabric's intermediary mappings. Fabric's meta service accepts any listed loader for any game version with
 * intermediary mappings, so asking it adds nothing but the network, and a check that asked it read an unreachable
 * network as an incompatible pack. Asking it fails these cases outright.
 */
class ModloaderValidatorFabricTest {
    private val fabric: FabricMeta = mockk()
    private val versionMeta: VersionMeta = mockk()

    init {
        every { versionMeta.fabric } returns fabric
        every { fabric.getLoaderDetails(any(), any()) } throws
                AssertionError("the configuration check asked Fabric's meta service over the network")
    }

    private fun check(loaderVersion: String, minecraftVersion: String): ConfigCheck =
        ModloaderValidator(versionMeta).checkModloaderVersion("Fabric", loaderVersion, minecraftVersion)

    @Test
    fun aCombinationTheManifestsKnowPassesWithoutAskingTheNetwork() {
        every { fabric.isVersionValid("0.15.11") } returns true
        every { fabric.isMinecraftSupported("1.20.6") } returns true

        val check = check("0.15.11", "1.20.6")

        assertTrue(check.modloaderVersionChecksPassed, "errors: ${check.encounteredErrors}")
    }

    // Holds before the fix as well, which refused an unlisted loader before asking anything; it pins that the loader
    // list still decides.
    @Test
    fun aLoaderTheManifestDoesNotListIsRefused() {
        every { fabric.isVersionValid("9.9.9") } returns false
        every { fabric.isMinecraftSupported("1.20.6") } returns true

        assertFalse(check("9.9.9", "1.20.6").modloaderVersionChecksPassed)
    }

    @Test
    fun aMinecraftVersionWithoutIntermediaryMappingsIsRefused() {
        every { fabric.isVersionValid("0.15.11") } returns true
        every { fabric.isMinecraftSupported("1.99.9") } returns false

        assertFalse(check("0.15.11", "1.99.9").modloaderVersionChecksPassed)
    }
}
