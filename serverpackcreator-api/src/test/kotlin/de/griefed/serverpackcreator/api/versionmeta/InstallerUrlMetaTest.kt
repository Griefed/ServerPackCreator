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
package de.griefed.serverpackcreator.api.versionmeta

import de.griefed.serverpackcreator.api.ApiWrapper
import de.griefed.serverpackcreator.api.versionmeta.fabric.FabricInstaller
import de.griefed.serverpackcreator.api.versionmeta.quilt.QuiltInstaller
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * Every installer version a manifest lists has its download URL from the first update on, and a refresh that lists a new
 * one names its URL too. Driven by a manifest of its own, so the answer depends on no upstream release.
 */
internal class InstallerUrlMetaTest {

    private val utilities = ApiWrapper.api(File("build/resources/test/serverpackcreator.properties")).utilities

    @TempDir
    lateinit var scratch: File

    /** A maven-metadata installer manifest listing [versions], the last of them the latest and the release. */
    private fun manifestListing(vararg versions: String): File = File(scratch, "installer-manifest.xml").apply {
        writeText(
            """<?xml version="1.0" encoding="UTF-8"?><metadata><versioning><latest>${versions.last()}</latest>""" +
                    """<release>${versions.last()}</release><versions>""" +
                    versions.joinToString("") { "<version>$it</version>" } +
                    "</versions></versioning></metadata>"
        )
    }

    @Test
    fun fabricNamesAUrlForEveryListedInstaller() {
        val manifest = manifestListing("1.0.1", "1.1.0")
        val installer = FabricInstaller(manifest, utilities)

        installer.update()
        Assertions.assertEquals(listOf("1.0.1", "1.1.0"), installer.installers)
        Assertions.assertEquals(setOf("1.0.1", "1.1.0"), installer.installerUrlMeta.keys, "after the first update")

        manifestListing("1.0.1", "1.1.0", "1.2.0")
        installer.update()
        Assertions.assertEquals(setOf("1.0.1", "1.1.0", "1.2.0"), installer.installerUrlMeta.keys, "after a refresh")
    }

    @Test
    fun quiltNamesAUrlForEveryListedInstaller() {
        val manifest = manifestListing("0.9.1", "0.9.2")
        val installer = QuiltInstaller(manifest, utilities)

        installer.update()
        Assertions.assertEquals(listOf("0.9.1", "0.9.2"), installer.installers)
        Assertions.assertEquals(setOf("0.9.1", "0.9.2"), installer.installerUrlMeta.keys, "after the first update")

        manifestListing("0.9.1", "0.9.2", "0.10.0")
        installer.update()
        Assertions.assertEquals(setOf("0.9.1", "0.9.2", "0.10.0"), installer.installerUrlMeta.keys, "after a refresh")
    }
}
