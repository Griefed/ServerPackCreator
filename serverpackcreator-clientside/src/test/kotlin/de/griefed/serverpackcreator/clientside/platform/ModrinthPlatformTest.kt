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
import de.griefed.serverpackcreator.clientside.metadata.FilenameStemDeriver

/**
 * Parses canned Modrinth JSON through [ModrinthPlatform] so the mapping of API-shapes onto
 * [ProjectFiles] is pinned without touching the network.
 */
internal class ModrinthPlatformTest {

    private val projectJson = """
        {
          "slug": "jei",
          "client_side": "required",
          "server_side": "unsupported",
          "loaders": ["fabric", "forge"],
          "game_versions": ["1.20.1"]
        }
    """.trimIndent()

    private val versionsJson = """
        [
          {
            "loaders": ["fabric"],
            "game_versions": ["1.20.1"],
            "dependencies": [
              {"project_id": "P7dR8mSH", "dependency_type": "required"},
              {"project_id": "ignored", "dependency_type": "optional"}
            ],
            "files": [{"filename": "jei-fabric-1.20.1-15.2.jar", "url": "https://cdn.modrinth.com/jei-fabric.jar"}]
          },
          {
            "loaders": ["forge"],
            "game_versions": ["1.20.1"],
            "dependencies": [],
            "files": [{"filename": "jei-forge-1.20.1-15.2.jar", "url": "https://cdn.modrinth.com/jei-forge.jar"}]
          }
        ]
    """.trimIndent()

    /** A fetcher answering the project- and versions-endpoints with the canned JSON above. */
    private val fetcher = HttpFetcher { url, _ ->
        when {
            url.endsWith("/version") -> versionsJson
            url.contains("/project/") -> projectJson
            else -> throw IllegalStateException("unexpected url $url")
        }
    }

    private val platform = ModrinthPlatform(fetcher)

    @Test
    fun handlesModrinthLinks() {
        Assertions.assertTrue(platform.handles("https://modrinth.com/mod/jei"))
        Assertions.assertFalse(platform.handles("https://www.curseforge.com/minecraft/mc-mods/jei"))
    }

    @Test
    fun resolvesDeclaredSidenessAndFiles() {
        val project = platform.resolve("https://modrinth.com/mod/jei/versions")

        Assertions.assertEquals("Modrinth", project.platform)
        Assertions.assertEquals("jei", project.slug)
        Assertions.assertEquals(DeclaredSupport.REQUIRED, project.clientSide)
        Assertions.assertEquals(DeclaredSupport.UNSUPPORTED, project.serverSide)
        Assertions.assertEquals(setOf("Fabric", "Forge"), project.loaders)
        Assertions.assertEquals(2, project.files.size)
    }

    @Test
    fun keepsOnlyRequiredDependenciesAndMarksFilesDownloadable() {
        val fabricFile = platform.resolve("https://modrinth.com/mod/jei").files
            .first { "Fabric" in it.loaders }
        Assertions.assertEquals(listOf("P7dR8mSH"), fabricFile.requiredDependencies)
        Assertions.assertFalse(fabricFile.locked)
        Assertions.assertEquals("https://cdn.modrinth.com/jei-fabric.jar", fabricFile.downloadUrl)
    }

    /**
     * Modrinth versions may carry more than one file, of which exactly one is the mod: authors attach
     * source jars, and those are flagged `"primary": false`. Shaped after `creativecore`, whose Fabric
     * group holds one stray `CreativeCore-sources.jar` among `CreativeCore_FABRIC_v*.jar` builds.
     */
    private val extraFilesJson = """
        [
          {
            "loaders": ["fabric"],
            "game_versions": ["26.2"],
            "dependencies": [],
            "files": [
              {"filename": "CreativeCore_FABRIC_v2.14.16_mc26.2.jar", "primary": true, "url": "https://cdn.modrinth.com/a.jar"},
              {"filename": "CreativeCore_FABRIC_SOURCE_v2.14.16_mc26.2.jar", "primary": false, "url": "https://cdn.modrinth.com/b.jar"}
            ]
          },
          {
            "loaders": ["fabric"],
            "game_versions": ["1.21.1"],
            "dependencies": [],
            "files": [
              {"filename": "CreativeCore_FABRIC_v2.13.39_mc1.21.1.jar", "primary": true, "url": "https://cdn.modrinth.com/c.jar"},
              {"filename": "CreativeCore-sources.jar", "primary": false, "url": "https://cdn.modrinth.com/d.jar"}
            ]
          },
          {
            "loaders": ["fabric"],
            "game_versions": ["1.10.2"],
            "dependencies": [],
            "files": [
              {"filename": "CreativeCore_v1.10.62_mc1.10.2.jar", "url": "https://cdn.modrinth.com/e.jar"}
            ]
          }
        ]
    """.trimIndent()

    /** The same two endpoints, answering with [extraFilesJson] instead. */
    private val extraFilesPlatform = ModrinthPlatform(
        HttpFetcher { url, _ ->
            when {
                url.endsWith("/version") -> extraFilesJson
                url.contains("/project/") -> projectJson
                else -> throw IllegalStateException("unexpected url $url")
            }
        }
    )

    /**
     * A source jar is not a mod file. It is never bootable, it is never worth scanning, and — the reason
     * this is pinned — one of them poisons the list-entry the whole verdict is published under.
     */
    @Test
    fun nonPrimaryFilesAreNotModFiles() {
        val fileNames = extraFilesPlatform.resolve("https://modrinth.com/mod/creativecore").fileNames

        Assertions.assertEquals(
            listOf(
                "CreativeCore_FABRIC_v2.14.16_mc26.2.jar",
                "CreativeCore_FABRIC_v2.13.39_mc1.21.1.jar",
                "CreativeCore_v1.10.62_mc1.10.2.jar"
            ),
            fileNames,
            "expected only the primary file of each version, plus the legacy version that flags none"
        )
    }

    /**
     * The defect the flag exists to stop, asserted where it actually hurt: `creativecore`'s Fabric group
     * shares no delimited prefix with `CreativeCore-sources`, so [FilenameStemDeriver] fell back to the
     * shortest name and published `CreativeCore-sources` as the clientside list-entry — an entry matching
     * nothing, which also made the crashing loader's entry differ from every other loader's and so slipped
     * past `ClientsideVerifier.targetDisprovingTheCrash`.
     */
    @Test
    fun aSourceJarDoesNotPoisonTheDerivedListEntry() {
        val fabricFiles = extraFilesPlatform.resolve("https://modrinth.com/mod/creativecore").files
            .filter { "Fabric" in it.loaders }

        Assertions.assertEquals(
            "CreativeCore_",
            FilenameStemDeriver.deriveStem(fabricFiles.map { it.fileName })
        )
    }

    /**
     * A search for an unknown mod id asks Modrinth's `/v2/search` for mods of that loader and Minecraft version, and
     * offers the hits' slugs in the order Modrinth ranked them.
     */
    @Test
    fun aSearchForAModIdAsksForModsOfThatLoaderAndVersionAndOffersTheirSlugs() {
        val asked = mutableListOf<String>()
        val searching = ModrinthPlatform(HttpFetcher { url, _ ->
            asked += url
            """{"hits":[{"slug":"first-hit","project_id":"AAAA"},{"slug":"second-hit","project_id":"BBBB"}]}"""
        })

        Assertions.assertEquals(
            listOf("first-hit", "second-hit"), searching.searchCandidates("mysterylib_v9", "LegacyFabric", "1.12.2")
        )
        val url = java.net.URLDecoder.decode(asked.single(), Charsets.UTF_8)
        Assertions.assertTrue(url.startsWith("https://api.modrinth.com/v2/search?"), url)
        Assertions.assertTrue("query=mysterylib_v9" in url, url)
        Assertions.assertTrue("""[["categories:legacy-fabric"],["versions:1.12.2"],["project_type:mod"]]""" in url, url)
    }

    /** A search that fails is no answer at all, so a caller can tell it from a search that found nothing. */
    @Test
    fun aFailedSearchIsNoAnswer() {
        val failing = ModrinthPlatform(HttpFetcher { _, _ -> throw java.io.IOException("offline") })

        Assertions.assertNull(failing.searchCandidates("mysterylib_v9", "Fabric", "1.20.1"))
    }

    /** The id and the facets reach Modrinth as data: characters that mean something in a query or in JSON cannot change the request. */
    @Test
    fun hostileCharactersInTheIdOrVersionStayData() {
        val asked = mutableListOf<String>()
        val searching = ModrinthPlatform(HttpFetcher { url, _ ->
            asked += url
            """{"hits":[]}"""
        })

        searching.searchCandidates("a b&facets=x\"]", "Fabric", "1.20\"]")

        val raw = asked.single()
        Assertions.assertTrue("query=a+b%26facets%3Dx%22%5D&" in raw, raw)
        Assertions.assertEquals(1, Regex("[?&]facets=").findAll(raw).count(), raw)
        val facets = java.net.URLDecoder.decode(raw.substringAfter("&facets=").substringBefore('&'), Charsets.UTF_8)
        Assertions.assertEquals(
            listOf(listOf("categories:fabric"), listOf("versions:1.20\"]"), listOf("project_type:mod")),
            com.fasterxml.jackson.databind.ObjectMapper().readValue(facets, List::class.java)
        )
    }

    /** A blank id has nothing to search for, so it is answered with nothing and costs no request. */
    @Test
    fun aBlankIdIsAnsweredWithNothingAndAsksNothing() {
        val asked = mutableListOf<String>()
        val searching = ModrinthPlatform(HttpFetcher { url, _ ->
            asked += url
            """{"hits":[{"slug":"popular"}]}"""
        })

        Assertions.assertEquals(emptyList<String>(), searching.searchCandidates("  ", "Fabric", "1.20.1"))
        Assertions.assertEquals(emptyList<String>(), asked)
    }
}
