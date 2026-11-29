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

import Translations
import de.griefed.serverpackcreator.api.ApiWrapper
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Pins that a `manifest.json` is read according to what it is, not just by its name.
 *
 * Two formats share the name: CurseForge's, with a nested `minecraft` object, and the one ServerPackCreator
 * writes into every server pack, with flat `minecraftVersion`/`modloader`/`modloaderVersion` fields. A server
 * pack uploaded as a modpack carries the latter, and reading it as CurseForge's threw a NullPointerException
 * that abandoned the whole modpack check.
 */
internal class ManifestJsonShapeTest {

    @TempDir
    lateinit var tempDir: File

    private val configurationHandler =
        ApiWrapper.api(File("build/resources/test/serverpackcreator.properties")).configurationHandler

    /** A modpack archive with the directories SPC requires and the given `manifest.json`. */
    private fun modpackZipWithManifest(name: String, manifest: String, modrinthIndex: String? = null): File {
        val zip = File(tempDir, "$name.zip")
        ZipOutputStream(zip.outputStream().buffered()).use { out ->
            out.putNextEntry(ZipEntry("mods/somemod.jar")); out.write(ByteArray(4)); out.closeEntry()
            out.putNextEntry(ZipEntry("config/someconfig.toml")); out.write("a = 1".toByteArray()); out.closeEntry()
            out.putNextEntry(ZipEntry("manifest.json")); out.write(manifest.toByteArray()); out.closeEntry()
            if (modrinthIndex != null) {
                out.putNextEntry(ZipEntry("modrinth.index.json")); out.write(modrinthIndex.toByteArray()); out.closeEntry()
            }
        }
        return zip
    }

    @Test
    fun aServerPackCreatorManifestSuppliesTheMinecraftVersionAndModloader() {
        val zip = modpackZipWithManifest(
            "serverPack",
            """
            {
              "files": [ "config", "config/someconfig.toml", "mods", "mods/somemod.jar" ],
              "minecraftVersion": "1.20.1",
              "modloader": "Fabric",
              "modloaderVersion": "0.15.7",
              "serverPackCreatorVersion": "develop-dd8831e12"
            }
            """.trimIndent()
        )
        val packConfig = PackConfig().apply { modpackDir = zip.absolutePath }

        configurationHandler.checkConfiguration(packConfig)

        Assertions.assertEquals("1.20.1", packConfig.minecraftVersion)
        Assertions.assertEquals("Fabric", packConfig.modloader)
        Assertions.assertEquals("0.15.7", packConfig.modloaderVersion)
    }

    @Test
    fun aManifestOfNeitherFormatIsSkippedRatherThanAbortingTheCheck() {
        val zip = modpackZipWithManifest("unknownManifest", """{ "something": "else" }""")
        val packConfig = PackConfig().apply { modpackDir = zip.absolutePath }

        Assertions.assertDoesNotThrow<ConfigCheck> { configurationHandler.checkConfiguration(packConfig) }
    }

    // Skipped, not merely survived: the launcher manifests after manifest.json are still consulted.
    @Test
    fun aManifestOfNeitherFormatLetsTheNextLauncherManifestSupplyTheValues() {
        val zip = modpackZipWithManifest(
            "unknownManifestWithIndex",
            """{ "something": "else" }""",
            """{ "formatVersion": 1, "game": "minecraft", "versionId": "1.0.0", "name": "A Modrinth Pack",
                 "dependencies": { "minecraft": "1.20.1", "fabric-loader": "0.15.7" } }"""
        )
        val packConfig = PackConfig().apply { modpackDir = zip.absolutePath }

        configurationHandler.checkConfiguration(packConfig)

        Assertions.assertEquals("1.20.1", packConfig.minecraftVersion)
        Assertions.assertEquals("Fabric", packConfig.modloader)
        Assertions.assertEquals("0.15.7", packConfig.modloaderVersion)
    }

    @Test
    fun aCurseForgeManifestWithoutModloadersIsReportedRatherThanAbortingTheCheck() {
        val zip = modpackZipWithManifest(
            "brokenCurse",
            """{ "minecraft": { "version": "1.20.1" }, "name": "Broken" }"""
        )
        val packConfig = PackConfig().apply { modpackDir = zip.absolutePath }

        val check = Assertions.assertDoesNotThrow<ConfigCheck> { configurationHandler.checkConfiguration(packConfig) }

        Assertions.assertTrue(
            check.modpackErrors.contains(Translations.configuration_log_error_zip_manifest.toString()),
            "expected the manifest error among ${check.modpackErrors}"
        )
    }
}
