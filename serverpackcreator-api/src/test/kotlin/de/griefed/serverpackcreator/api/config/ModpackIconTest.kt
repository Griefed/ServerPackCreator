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
import de.griefed.serverpackcreator.api.utilities.common.Utilities
import de.griefed.serverpackcreator.api.utilities.common.WebUtilities
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.URL

/**
 * Pins that reading a launcher manifest records the icon it names without fetching it, and that only
 * [ConfigurationHandler.downloadModpackIcon] fetches it. The configuration check reads manifests, so a fetch there
 * would put a request to whatever URL a modpack's manifest names into every check, the web service's included.
 */
internal class ModpackIconTest {
    private val api = ApiWrapper.api(File("build/resources/test/serverpackcreator.properties"))

    /** Fails the test the moment anything tries to download. */
    private val noNetwork = mockk<WebUtilities>().also { webUtilities ->
        every { webUtilities.downloadFile(any<File>(), any<URL>()) } throws
                AssertionError("reading the manifest asked the network")
    }

    private fun downloadSucceeding(succeeds: Boolean) = mockk<WebUtilities>().also { webUtilities ->
        every { webUtilities.downloadFile(any<File>(), any<URL>()) } returns succeeds
    }

    private fun utilitiesWith(webUtilities: WebUtilities) =
        Utilities(webUtilities, api.utilities.jsonUtilities, api.utilities.xmlUtilities)

    private fun parserWith(webUtilities: WebUtilities) =
        ModpackManifestParser(api.apiProperties, utilitiesWith(webUtilities))

    private fun handlerWith(webUtilities: WebUtilities) =
        ConfigurationHandler(api.versionMeta, api.apiProperties, utilitiesWith(webUtilities), api.apiPlugins)

    private fun curseForgeInstance(directory: File) = File(directory, "minecraftinstance.json").apply {
        writeText(
            """
            {
              "baseModLoader": {"name":"forge-40.2.0","forgeVersion":"40.2.0","minecraftVersion":"1.18.2"},
              "installedModpack": {"thumbnailUrl":"https://example.com/icon.png"},
              "name": "IconPack",
              "projectID": "111",
              "fileID": "222"
            }
            """.trimIndent()
        )
    }

    private fun atLauncherInstance(directory: File) = File(directory, "instance.json").apply {
        writeText(
            """
            {
              "id": "1.20.1",
              "launcher": {
                "name": "AtlPack",
                "loaderVersion": {"type": "Forge", "version": "47.2.0"},
                "curseForgeProject": {"id": 333, "logo": {"thumbnailUrl": "https://example.com/atl-icon.png"}}
              },
              "curseForgeFile": {"id": 444}
            }
            """.trimIndent()
        )
    }

    private fun iconNamed(name: String) = File(api.apiProperties.iconsDirectory.absolutePath, "$name.png").absolutePath

    @Test
    fun readingACurseForgeInstanceRecordsItsIconWithoutFetchingIt(@TempDir directory: File) {
        val packConfig = PackConfig()

        parserWith(noNetwork).updateConfigModelFromMinecraftInstance(packConfig, curseForgeInstance(directory))

        Assertions.assertEquals("https://example.com/icon.png", packConfig.modpackIconUrl)
        Assertions.assertEquals("", packConfig.serverIconPath)
    }

    @Test
    fun readingAnATLauncherInstanceRecordsItsIconWithoutFetchingIt(@TempDir directory: File) {
        val packConfig = PackConfig()

        parserWith(noNetwork).updateConfigModelFromATLauncherInstance(packConfig, atLauncherInstance(directory))

        Assertions.assertEquals("https://example.com/atl-icon.png", packConfig.modpackIconUrl)
        Assertions.assertEquals("", packConfig.serverIconPath)
    }

    /** `checkManifests` is the published entry the configuration check reads every manifest through. */
    @Test
    fun theConfigurationHandlersManifestCheckAsksNoNetwork(@TempDir directory: File) {
        curseForgeInstance(directory)
        val packConfig = PackConfig()

        handlerWith(noNetwork).checkManifests(directory.absolutePath, packConfig)

        Assertions.assertEquals("IconPack", packConfig.name)
        Assertions.assertEquals("", packConfig.serverIconPath)
    }

    @Test
    fun downloadingTheIconPointsTheServerIconAtIt() {
        val packConfig = PackConfig().apply {
            name = "IconPack"
            modpackIconUrl = "https://example.com/icon.png"
        }

        val downloaded = parserWith(downloadSucceeding(true)).downloadModpackIcon(packConfig)

        Assertions.assertTrue(downloaded)
        Assertions.assertEquals(iconNamed("IconPack"), packConfig.serverIconPath)
    }

    @Test
    fun aFailedDownloadLeavesTheServerIconAlone() {
        val packConfig = PackConfig().apply {
            name = "IconPack"
            modpackIconUrl = "https://example.com/icon.png"
        }

        Assertions.assertFalse(parserWith(downloadSucceeding(false)).downloadModpackIcon(packConfig))
        Assertions.assertEquals("", packConfig.serverIconPath)
    }

    @Test
    fun withoutAnIconNothingIsFetched() {
        val packConfig = PackConfig().apply { name = "IconPack" }

        Assertions.assertFalse(parserWith(noNetwork).downloadModpackIcon(packConfig))
        Assertions.assertEquals("", packConfig.serverIconPath)
    }

    /** A manifest names the URL, so only the schemes a thumbnail is served over are fetched; `file:` is not one. */
    @Test
    fun anIconUrlThatIsNotHttpIsNotFetched() {
        for (url in listOf("file:///etc/hosts", "jar:file:///tmp/a.jar!/icon.png", "ftp://example.com/icon.png")) {
            val packConfig = PackConfig().apply {
                name = "IconPack"
                modpackIconUrl = url
            }

            Assertions.assertFalse(parserWith(noNetwork).downloadModpackIcon(packConfig), url)
            Assertions.assertEquals("", packConfig.serverIconPath, url)
        }
    }

    /** A manifest names the modpack too, and the icon's file takes its name, so a path in it must not escape. */
    @Test
    fun anIconNamedWithAPathStaysInTheIconsDirectory() {
        val packConfig = PackConfig().apply {
            name = "../../escaped"
            modpackIconUrl = "https://example.com/icon.png"
        }

        Assertions.assertTrue(parserWith(downloadSucceeding(true)).downloadModpackIcon(packConfig))
        Assertions.assertEquals(iconNamed("escaped"), packConfig.serverIconPath)
    }

    /** A URL scheme is case-insensitive, so `HTTP://` is fetched like `http://`. */
    @Test
    fun anUppercaseSchemeIsFetched() {
        for (url in listOf("HTTP://example.com/icon.png", "HtTpS://example.com/icon.png")) {
            val packConfig = PackConfig().apply {
                name = "IconPack"
                modpackIconUrl = url
            }

            Assertions.assertTrue(parserWith(downloadSucceeding(true)).downloadModpackIcon(packConfig), url)
            Assertions.assertEquals(iconNamed("IconPack"), packConfig.serverIconPath, url)
        }
    }

    /** A manifest without a name has no icon file to name, whether the name is absent, empty or only a separator. */
    @Test
    fun anIconWithoutAUsableNameIsNotFetched() {
        for (iconName in listOf(null, "", "   ", "/", "../", "pack/")) {
            val packConfig = PackConfig().apply {
                name = iconName
                modpackIconUrl = "https://example.com/icon.png"
            }

            Assertions.assertFalse(parserWith(noNetwork).downloadModpackIcon(packConfig), "'$iconName'")
            Assertions.assertEquals("", packConfig.serverIconPath, "'$iconName'")
        }
    }

    /** A URL that does not parse, or names no host or scheme, is refused without a request. */
    @Test
    fun aMalformedIconUrlIsNotFetched() {
        for (url in listOf("http://exa mple.com/icon.png", "http://", "not a url", "icon.png", "//example.com/icon.png", "")) {
            val packConfig = PackConfig().apply {
                name = "IconPack"
                modpackIconUrl = url
            }

            Assertions.assertFalse(parserWith(noNetwork).downloadModpackIcon(packConfig), "'$url'")
            Assertions.assertEquals("", packConfig.serverIconPath, "'$url'")
        }
    }

    /** An ATLauncher instance's icon is recorded when its manifest is read and fetched, under the pack's name, on request. */
    @Test
    fun anATLauncherInstanceIconIsDownloadedOnRequest(@TempDir directory: File) {
        val packConfig = PackConfig()
        val parser = parserWith(downloadSucceeding(true))
        parser.updateConfigModelFromATLauncherInstance(packConfig, atLauncherInstance(directory))

        Assertions.assertTrue(parser.downloadModpackIcon(packConfig))
        Assertions.assertEquals(iconNamed("AtlPack"), packConfig.serverIconPath)
    }

    /** An ATLauncher instance without a CurseForge logo names no icon, so nothing is fetched. */
    @Test
    fun anATLauncherInstanceWithoutALogoFetchesNothing(@TempDir directory: File) {
        val instance = File(directory, "instance.json").apply {
            writeText(
                """
                {
                  "id": "1.20.1",
                  "launcher": {"name": "AtlPack", "loaderVersion": {"type": "Forge", "version": "47.2.0"}}
                }
                """.trimIndent()
            )
        }
        val packConfig = PackConfig()
        val parser = parserWith(noNetwork)
        parser.updateConfigModelFromATLauncherInstance(packConfig, instance)

        Assertions.assertNull(packConfig.modpackIconUrl)
        Assertions.assertFalse(parser.downloadModpackIcon(packConfig))
        Assertions.assertEquals("", packConfig.serverIconPath)
    }

    /** Generating a configuration from a modpack is where the GUI's modpack scan and `-cgen` get the icon from. */
    @Test
    fun generatingAConfigurationFromAModpackStillFetchesItsIcon(@TempDir directory: File) {
        curseForgeInstance(directory)

        val packConfig = handlerWith(downloadSucceeding(true)).generateConfigFromModpack(directory)

        Assertions.assertEquals(iconNamed("IconPack"), packConfig.serverIconPath)
    }
}
