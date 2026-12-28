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
package de.griefed.serverpackcreator.clientside
import de.griefed.serverpackcreator.api.ApiWrapper
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Assumptions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import de.griefed.serverpackcreator.clientside.boot.AttemptDirectory
import de.griefed.serverpackcreator.clientside.selection.BootCandidateSelector
import de.griefed.serverpackcreator.clientside.boot.BootVerifier
import de.griefed.serverpackcreator.clientside.platform.DeclaredSupport
import de.griefed.serverpackcreator.clientside.platform.JarDownloader
import de.griefed.serverpackcreator.clientside.metadata.LearnedModIds
import de.griefed.serverpackcreator.clientside.version.LoaderVersionPolicy
import de.griefed.serverpackcreator.clientside.version.LoaderVersionResolver
import de.griefed.serverpackcreator.clientside.platform.ModFile
import de.griefed.serverpackcreator.clientside.platform.ModPlatform
import de.griefed.serverpackcreator.clientside.platform.ProjectFiles

/**
 * Drives the **learning** through the real staging join and across two candidates, which is the whole
 * claim: an id one grind could not resolve becomes resolvable because an earlier grind downloaded the
 * project and read its descriptor.
 *
 * The library here is deliberately unresolvable by every route that exists without learning — its mod id
 * (`mysterylib_v9`) is nothing like its project ref (`weird-slug`), it is in no alias table, it matches no
 * module shape, and the platform does not answer to the id. The only way to know is to have seen the jar.
 *
 * That is `yet_another_config_lib_v3` in miniature, and the reason it is worth automating: the entry added
 * to `KnownModIds` for YACL today cost a wasted boot, a log grep and two platform lookups, for a fact
 * staging held in its hands the first time anything staged YACL.
 *
 * Harness shape is [DependencyBacktrackStagingTest]'s — fake platform, real jars written to disk,
 * generation made unreachable so every assertion is about staging.
 *
 * @author Griefed
 */
internal class LearnedMappingStagingTest {

    private val apiWrapper = ApiWrapper.api(File("build/resources/test/serverpackcreator.properties"))
    private val resolver = LoaderVersionResolver(apiWrapper.versionMeta)

    private val fabricRelease = apiWrapper.versionMeta.minecraft.serverReleases()
        .map { it.minecraftVersion }
        .first { resolver.latest("Fabric", it) != null }

    private val unbootableLoaderVersion = object : LoaderVersionPolicy {
        override fun preferredVersion(loader: String, minecraftVersion: String) = "0.0.0-no-such-build"
        override fun latestVersion(loader: String, minecraftVersion: String) = "0.0.0-no-such-build"
    }

    private fun fabricFile(fileName: String, version: String, dependencies: List<String> = emptyList()) =
        ModFile(fileName, setOf("Fabric"), setOf(fabricRelease), "https://cdn/$fileName", null, dependencies, version)

    /** Staged by ref from its platform page, which is how the library's id gets seen at all. */
    private val library = ProjectFiles(
        platform = "Modrinth", slug = "weird-slug", projectUrl = "https://modrinth.com/mod/weird-slug",
        clientSide = DeclaredSupport.UNKNOWN, serverSide = DeclaredSupport.UNKNOWN,
        files = listOf(fabricFile("MysteryLib-9.0.0.jar", "9.0.0"))
    )

    /** The first grind: its platform page links the library, so staging fetches and reads it. */
    private val teacher = ProjectFiles(
        platform = "Modrinth", slug = "teacher", projectUrl = "https://modrinth.com/mod/teacher",
        clientSide = DeclaredSupport.UNKNOWN, serverSide = DeclaredSupport.UNKNOWN,
        files = listOf(fabricFile("Teacher-1.0.0.jar", "1.0.0", listOf("weird-slug")))
    )

    /** The second grind: it needs the same library, and only its **mod id** appears anywhere. */
    private val learner = ProjectFiles(
        platform = "Modrinth", slug = "learner", projectUrl = "https://modrinth.com/mod/learner",
        clientSide = DeclaredSupport.UNKNOWN, serverSide = DeclaredSupport.UNKNOWN,
        files = listOf(fabricFile("Learner-1.0.0.jar", "1.0.0"))
    )

    /** A search hit that merely resembles the id: its jar declares another one. */
    private val decoy = ProjectFiles(
        platform = "Modrinth", slug = "decoy-slug", projectUrl = "https://modrinth.com/mod/decoy-slug",
        clientSide = DeclaredSupport.UNKNOWN, serverSide = DeclaredSupport.UNKNOWN,
        files = listOf(fabricFile("Decoy-1.0.0.jar", "1.0.0"))
    )

    private val descriptors = mapOf(
        "Decoy-1.0.0.jar" to """"id":"decoy_lib","version":"1.0.0"""",
        "Teacher-1.0.0.jar" to """"id":"teacher","version":"1.0.0"""",
        "MysteryLib-9.0.0.jar" to """"id":"mysterylib_v9","version":"9.0.0"""",
        "Learner-1.0.0.jar" to """"id":"learner","version":"1.0.0","depends":{"mysterylib_v9":"*"}"""
    )

    /** What a text search for an id offers, and every id it was asked about. Empty unless a test sets it. */
    private var searchHits: List<String>? = emptyList()
    private val searchedFor = mutableListOf<String>()

    /** Answers by ref only — asking for the library by its mod id gets nothing, as a real platform would. */
    private val platform = object : ModPlatform {
        override val name: String = "Modrinth"
        override fun handles(projectUrl: String): Boolean = true
        override fun resolve(projectUrl: String): ProjectFiles = teacher
        override fun resolveDependency(nativeRef: String, minecraftVersion: String?): ProjectFiles? =
            when (nativeRef) {
                "weird-slug" -> library
                "decoy-slug" -> decoy
                else -> if (nativeRef.startsWith("decoy-")) decoy.copy(slug = nativeRef) else null
            }

        override fun searchCandidates(modId: String, loader: String, minecraftVersion: String): List<String>? {
            searchedFor += modId
            return searchHits
        }
    }

    /** Every file the staging join asked for, so a probe that should not have happened is visible. */
    private val fetched = mutableListOf<String>()

    private val downloader = JarDownloader { modFile, targetDirectory ->
        fetched += modFile.fileName
        val body = descriptors[modFile.fileName] ?: return@JarDownloader null
        targetDirectory.mkdirs()
        File(targetDirectory, modFile.fileName).also { jar ->
            JarOutputStream(jar.outputStream()).use { out ->
                out.putNextEntry(JarEntry("fabric.mod.json"))
                out.write("""{"schemaVersion":1,$body}""".toByteArray())
                out.closeEntry()
            }
        }
    }

    /**
     * The learner as its page really looks in the reported case: the library is **linked**, and linked as
     * optional, so `requiredDependencies` never mentions it and only the jar's `depends` does.
     */
    private val learnerLinkingTheLibrary = learner.copy(
        files = listOf(
            fabricFile("Learner-1.0.0.jar", "1.0.0").copy(relatedDependencies = listOf("weird-slug"))
        )
    )

    private fun verifier(workDir: File, learned: LearnedModIds) = BootVerifier(
        apiWrapper = apiWrapper,
        platform = platform,
        httpDownloader = downloader,
        loaderVersionPolicy = unbootableLoaderVersion,
        workDirectory = workDir,
        learnedModIds = learned
    )

    private fun stagedMods(workDir: File, slug: String): List<String> =
        File(workDir, AttemptDirectory.nameFor("Modrinth", slug, "Fabric", BootCandidateSelector.minecraftLine(fabricRelease)) + "/modpack/mods")
            .listFiles()?.map { it.name }?.sorted() ?: emptyList()

    /**
     * **The claim.** Grind the teacher first — its page links the library by ref, so the jar is fetched and
     * its `mysterylib_v9` recorded. Then grind the learner, whose only reference to the same library is that
     * mod id: it now stages, where before it would have been filed as "maps to nothing this platform
     * carries" and the boot spent without it.
     */
    @Test
    fun anIdLearnedFromOneGrindResolvesForTheNext(@TempDir workDir: File) {
        val learned = LearnedModIds()

        verifier(workDir, learned).prepareBootPack(teacher, "Fabric")
        Assertions.assertEquals(
            listOf("MysteryLib-9.0.0.jar", "Teacher-1.0.0.jar"),
            stagedMods(workDir, "teacher"),
            "the teacher's own page links the library by ref, so this much needs no learning"
        )
        Assertions.assertEquals(
            "weird-slug", learned.refFor("mysterylib_v9", "Modrinth"),
            "and reading that jar is what teaches the id"
        )

        verifier(workDir, learned).prepareBootPack(learner, "Fabric")

        Assertions.assertEquals(
            listOf("Learner-1.0.0.jar", "MysteryLib-9.0.0.jar"),
            stagedMods(workDir, "learner"),
            "the learner names only the mod id, which nothing but the earlier grind could resolve"
        )
    }

    /**
     * **Step 4, and the `do-a-barrel-roll` case exactly.** Nothing has been learned, the id resolves to
     * nothing by spelling, and the only trace of the library anywhere is an **optional** link on the
     * candidate's own page. Staging asks that link what it is, recognises the id, and stages it — instead
     * of booting without a library the loader immediately demands.
     */
    @Test
    fun anUnresolvedRequiredIdIsAnsweredByAskingTheLinkedProjects(@TempDir workDir: File) {
        val learned = LearnedModIds()

        verifier(workDir, learned).prepareBootPack(learnerLinkingTheLibrary, "Fabric")

        Assertions.assertEquals(
            listOf("Learner-1.0.0.jar", "MysteryLib-9.0.0.jar"),
            stagedMods(workDir, "learner"),
            "the optional link was the only route to a library the jar hard-depends on"
        )
        Assertions.assertEquals(
            "weird-slug", learned.refFor("mysterylib_v9", "Modrinth"),
            "and what the probe read is kept, so no later candidate pays for it again"
        )
    }

    /**
     * **The cost rule: nothing is probed while the id still resolves.** Probing is only worth a download
     * because the alternative is a wasted container; spending one when the answer was already available
     * would make every well-formed pack pay for the malformed ones.
     */
    @Test
    fun nothingIsProbedWhileTheIdStillResolves(@TempDir workDir: File) {
        val learned = LearnedModIds()
        learned.learn("Modrinth", "weird-slug", setOf("mysterylib_v9"))
        fetched.clear()

        verifier(workDir, learned).prepareBootPack(learnerLinkingTheLibrary, "Fabric")

        Assertions.assertEquals(
            listOf("Learner-1.0.0.jar", "MysteryLib-9.0.0.jar"), fetched.sorted(),
            "the candidate and the library it needs, each fetched once and nothing else: $fetched"
        )
    }

    /**
     * The counterweight: with nothing learned, the same second grind stages the candidate alone. Without
     * this the test above would pass just as well against a platform that answered to mod ids, and would be
     * proving nothing about learning.
     */
    @Test
    fun withoutTheEarlierGrindTheSameIdResolvesToNothing(@TempDir workDir: File) {
        verifier(workDir, LearnedModIds()).prepareBootPack(learner, "Fabric")

        Assertions.assertEquals(
            listOf("Learner-1.0.0.jar"),
            stagedMods(workDir, "learner"),
            "mysterylib_v9 is in no table, matches no shape, and the platform does not answer to it"
        )
    }

    /**
     * **B37.** The id is linked by nobody, learned by nobody and in no table, so only a search can find it. The search
     * offers a decoy first and the library second; each is downloaded and read, and only the jar declaring the id is
     * staged. Both are learned, so neither costs a later candidate a download.
     */
    @Test
    fun anIdNothingElseResolvesIsFoundBySearchingAndConfirmedByTheJar(@TempDir workDir: File) {
        val learned = LearnedModIds()
        searchHits = listOf("decoy-slug", "weird-slug")

        verifier(workDir, learned).prepareBootPack(learner, "Fabric")

        Assertions.assertEquals(listOf("Learner-1.0.0.jar", "MysteryLib-9.0.0.jar"), stagedMods(workDir, "learner"))
        Assertions.assertEquals(listOf("mysterylib_v9"), searchedFor)
        Assertions.assertEquals("weird-slug", learned.refFor("mysterylib_v9", "Modrinth"))
        Assertions.assertEquals("decoy-slug", learned.refFor("decoy_lib", "Modrinth"), "what a probe read is kept")
    }

    /** A hit whose jar declares another id is read and learned, and never staged: a name is not an id. */
    @Test
    fun aSearchHitWhoseJarDeclaresAnotherIdIsNotStaged(@TempDir workDir: File) {
        val learned = LearnedModIds()
        searchHits = listOf("decoy-slug")

        verifier(workDir, learned).prepareBootPack(learner, "Fabric")

        Assertions.assertEquals(listOf("Learner-1.0.0.jar"), stagedMods(workDir, "learner"))
        Assertions.assertTrue("Decoy-1.0.0.jar" in fetched, "the hit was downloaded to be read: $fetched")
        Assertions.assertEquals("decoy-slug", learned.refFor("decoy_lib", "Modrinth"))
    }

    /** The cost rule again: an id that resolves is never searched for. */
    @Test
    fun nothingIsSearchedWhileTheIdStillResolves(@TempDir workDir: File) {
        val learned = LearnedModIds()
        learned.learn("Modrinth", "weird-slug", setOf("mysterylib_v9"))
        searchHits = listOf("decoy-slug", "weird-slug")

        verifier(workDir, learned).prepareBootPack(learner, "Fabric")

        Assertions.assertEquals(emptyList<String>(), searchedFor)
    }

    /** The candidate's own page is cheaper evidence than a search, so a linked project that answers ends it. */
    @Test
    fun theLinkedProjectsAreAskedBeforeAnySearch(@TempDir workDir: File) {
        searchHits = listOf("decoy-slug", "weird-slug")

        verifier(workDir, LearnedModIds()).prepareBootPack(learnerLinkingTheLibrary, "Fabric")

        Assertions.assertEquals(listOf("Learner-1.0.0.jar", "MysteryLib-9.0.0.jar"), stagedMods(workDir, "learner"))
        Assertions.assertEquals(emptyList<String>(), searchedFor)
    }

    /** Each probe is a download, so a search that offers many decoys costs a bounded number of them. */
    @Test
    fun aSearchCostsAtMostABoundedNumberOfDownloads(@TempDir workDir: File) {
        searchHits = (1..10).map { "decoy-$it" }
        fetched.clear()

        verifier(workDir, LearnedModIds()).prepareBootPack(learner, "Fabric")

        Assertions.assertEquals(
            BootVerifier.MAX_SEARCH_PROBES, fetched.count { it == "Decoy-1.0.0.jar" }, "probes: $fetched"
        )
    }

    /**
     * A search that answered nothing is not asked again in the same process: every later candidate declaring the same
     * unresolvable id would otherwise pay a search and its downloads, on every pass of the grinder.
     */
    @Test
    fun aSearchThatFoundNothingIsNotRepeatedForTheNextCandidate(@TempDir workDir: File) {
        val learned = LearnedModIds()
        searchHits = listOf("decoy-slug")
        fetched.clear()

        verifier(File(workDir, "first"), learned).prepareBootPack(learner, "Fabric")
        verifier(File(workDir, "second"), learned).prepareBootPack(learner, "Fabric")

        Assertions.assertEquals(listOf("mysterylib_v9"), searchedFor, "searched once, for the first candidate")
        Assertions.assertEquals(1, fetched.count { it == "Decoy-1.0.0.jar" }, "probes: $fetched")
    }

    /**
     * The search was faceted by the exact version being booted, so a fruitless search recorded at exactly that
     * version means exactly this search already failed and must not be paid for again.
     */
    @Test
    fun aRecordedFruitlessSearchAtTheVersionBeingBootedIsNotRepeated(@TempDir workDir: File) {
        val learned = LearnedModIds()
        learned.recordFruitlessSearch("Modrinth", "mysterylib_v9", "Fabric", fabricRelease)
        searchHits = listOf("decoy-slug")

        verifier(workDir, learned).prepareBootPack(learner, "Fabric")

        Assertions.assertEquals(emptyList<String>(), searchedFor, "the memo must hit for the version being booted")
    }

    /**
     * The memo is keyed by plain strings: recording under the line's string stands for a search made at another
     * version than the one booted, and only a version-keyed lookup ignores it — the searches are different searches.
     */
    @Test
    fun aFruitlessSearchAtAnotherVersionOfTheSameLineDoesNotSuppressThisOne(@TempDir workDir: File) {
        val line = BootCandidateSelector.minecraftLine(fabricRelease)
        Assumptions.assumeTrue(line != fabricRelease, "the newest release is its own line; nothing to tell apart")
        val learned = LearnedModIds()
        learned.recordFruitlessSearch("Modrinth", "mysterylib_v9", "Fabric", line)
        searchHits = listOf("decoy-slug")

        verifier(workDir, learned).prepareBootPack(learner, "Fabric")

        Assertions.assertEquals(listOf("mysterylib_v9"), searchedFor, "a fruitless search at another version must not suppress this one")
    }

    /** The memo key trims and lowercases the id like the mapping key does, so casing and padding share one entry. */
    @Test
    fun anIdDifferingOnlyInCaseAndSpacesSharesOneMemoEntry() {
        val learned = LearnedModIds()
        learned.recordFruitlessSearch("Modrinth", " MysteryLib_V9 ", "Fabric", "1.21.1")

        Assertions.assertTrue(
            learned.searchWasFruitless("Modrinth", "mysterylib_v9", "Fabric", "1.21.1"),
            "the memo key normalizes the id"
        )
    }

    /** A search that could not be made is no answer, so the next candidate asks again rather than inheriting a failure. */
    @Test
    fun aSearchThatCouldNotBeMadeIsAskedAgainForTheNextCandidate(@TempDir workDir: File) {
        val learned = LearnedModIds()
        searchHits = null

        verifier(File(workDir, "first"), learned).prepareBootPack(learner, "Fabric")
        verifier(File(workDir, "second"), learned).prepareBootPack(learner, "Fabric")

        Assertions.assertEquals(listOf("mysterylib_v9", "mysterylib_v9"), searchedFor, "asked once per candidate")
    }

    /** A hit that could not even be read is no answer either, so the search stays unremembered and the next candidate asks again. */
    @Test
    fun aHitThatCouldNotBeReadLeavesTheSearchUnremembered(@TempDir workDir: File) {
        val learned = LearnedModIds()
        searchHits = listOf("vanished-slug")

        verifier(File(workDir, "first"), learned).prepareBootPack(learner, "Fabric")
        verifier(File(workDir, "second"), learned).prepareBootPack(learner, "Fabric")

        Assertions.assertEquals(listOf("mysterylib_v9", "mysterylib_v9"), searchedFor, "asked once per candidate")
    }
}
