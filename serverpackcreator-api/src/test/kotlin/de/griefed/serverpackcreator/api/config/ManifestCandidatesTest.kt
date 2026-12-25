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

import de.griefed.serverpackcreator.api.ApiProperties
import de.griefed.serverpackcreator.api.utilities.common.Utilities
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Files

/**
 * Guards [ModpackManifestParser.manifestCandidates] — the list of files that define a modpack.
 *
 * It exists so a caller can ask whether a modpack's manifests changed without duplicating the paths;
 * the GUI's config-editor does exactly that, to avoid re-parsing a multi-megabyte
 * `minecraftinstance.json` on every keystroke-pause. A list that drifts from the one
 * [ModpackManifestParser.checkManifests] actually consults would make that memo miss real edits, which
 * is the failure this pins against. Same rule as `FacadeConstantDelegationTest`: a second copy of a
 * value is a bug waiting to happen.
 */
internal class ManifestCandidatesTest {

    private val properties = mockk<ApiProperties>(relaxed = true)

    init {
        // A relaxed mock's modpacksDirectory only differs from a test's parent by accident; pin it explicitly.
        every { properties.modpacksDirectory } returns File("/a/directory/no/test/uses")
    }

    private val parser = ModpackManifestParser(properties, mockk<Utilities>(relaxed = true))

    /**
     * Pins the exact set and order of candidates. Order is meaningful: `checkManifests` takes the first
     * that exists, so moving an entry changes which launcher wins for a pack carrying two manifests.
     */
    @Test
    fun everyLauncherManifestIsACandidateInConsultOrder() {
        val modpack = File("/packs/MyPack").absoluteFile
        val expected = listOf(
            File(modpack, "minecraftinstance.json"),
            File(modpack, "manifest.json"),
            File(modpack, "modrinth.index.json"),
            File(modpack, "instance.json"),
            File(modpack.parentFile, "instance.json"),
            File(modpack.parentFile, "mmc-pack.json"),
            File(modpack.parentFile, "instance.cfg")
        )
        Assertions.assertEquals(expected, parser.manifestCandidates(modpack.absolutePath))
    }

    /**
     * Pins that the candidates are reported whether or not they exist. A memo keyed on their state has
     * to know about a manifest that is about to be *created*, so filtering to existing files here would
     * make an appearing manifest invisible.
     */
    @Test
    fun candidatesAreReportedEvenWhenAbsent() {
        val candidates = parser.manifestCandidates(File("/nonexistent/pack").absolutePath)
        Assertions.assertEquals(7, candidates.size)
        Assertions.assertTrue(candidates.none { it.exists() }, "precondition: none of these exist")
    }

    /**
     * Pins that the published facade reads the parser rather than holding its own copy of the paths.
     * Compared by value because both sides construct fresh `File` objects; the drift this catches is a
     * re-introduced literal list, which would differ in content.
     */
    @Test
    fun theConfigurationHandlerFacadeReportsTheSameCandidates() {
        val modpack = File("/packs/MyPack").absoluteFile
        val handler = ConfigurationHandler(
            mockk(relaxed = true),
            mockk<ApiProperties>(relaxed = true),
            mockk<Utilities>(relaxed = true),
            mockk(relaxed = true)
        )
        Assertions.assertEquals(
            parser.manifestCandidates(modpack.absolutePath),
            handler.manifestCandidates(modpack.absolutePath)
        )
    }

    /**
     * A directory that is not inside a launcher instance has no meaningful parent, so its parent's three instance
     * manifests are not candidates; its own four still are, in the same order.
     */
    @Test
    fun aDirectoryOutsideAnInstanceFolderOffersOnlyItsOwnManifests() {
        val modpack = File("/packs/MyPack").absoluteFile
        Assertions.assertEquals(
            listOf(
                File(modpack, "minecraftinstance.json"),
                File(modpack, "manifest.json"),
                File(modpack, "modrinth.index.json"),
                File(modpack, "instance.json")
            ),
            parser.manifestCandidates(modpack.absolutePath, parentIsInstanceFolder = false)
        )
    }

    /** A directory directly inside SPC's modpacks directory is an archive's extraction, so its parent is no instance. */
    @Test
    fun anExtractionIntoTheModpacksDirectoryOffersOnlyItsOwnManifests() {
        val modpacks = File("/spc/home/modpacks").absoluteFile
        val properties = mockk<ApiProperties>(relaxed = true)
        every { properties.modpacksDirectory } returns modpacks
        val extracting = ModpackManifestParser(properties, mockk<Utilities>(relaxed = true))

        Assertions.assertEquals(4, extracting.manifestCandidates(File(modpacks, "upload").absolutePath).size)
        Assertions.assertEquals(7, extracting.manifestCandidates(File(modpacks, "Instance/.minecraft").absolutePath).size)
    }

    /**
     * A relative destination's parent candidates are absolute, as [ModpackManifestParser.parentIsInstanceFolder] reads
     * the parent, so the candidates and the check that decides whether to offer them name the same directory.
     */
    @Test
    fun aRelativeDestinationsParentCandidatesAreAbsolute() {
        val candidates = parser.manifestCandidates("pack", parentIsInstanceFolder = true)
        val parent = File("pack").absoluteFile.parentFile
        Assertions.assertEquals(
            listOf(
                File(parent, "instance.json"),
                File(parent, "mmc-pack.json"),
                File(parent, "instance.cfg")
            ),
            candidates.takeLast(3)
        )
    }

    /** A destination with no parent at all — the filesystem root — offers only its own four candidates. */
    @Test
    fun aDestinationWithoutAParentHasOnlyItsOwnCandidates() {
        Assertions.assertEquals(
            listOf(
                File("/minecraftinstance.json"),
                File("/manifest.json"),
                File("/modrinth.index.json"),
                File("/instance.json")
            ),
            parser.manifestCandidates("/", parentIsInstanceFolder = true)
        )
    }

    /**
     * The rule is about the directory, not the spelling of its path: [ModpackManifestParser.parentIsInstanceFolder]
     * compares canonical files, so a modpacks directory reached through a symlink is still recognised as the modpacks
     * directory, and a pack directly inside it is an archive extraction rather than an instance folder.
     */
    @Test
    fun aModpacksDirectoryReachedThroughASymlinkIsStillTheModpacksDirectory(@TempDir tmp: File) {
        val real = File(tmp, "real").apply { mkdirs() }
        val link = File(tmp, "link")
        Files.createSymbolicLink(link.toPath(), real.toPath())
        val properties = mockk<ApiProperties>(relaxed = true)
        every { properties.modpacksDirectory } returns link
        val viaLink = ModpackManifestParser(properties, mockk<Utilities>(relaxed = true))

        Assertions.assertFalse(
            viaLink.parentIsInstanceFolder(File(real, "pack").absolutePath),
            "A symlinked modpacks directory must still be recognised as the modpacks directory."
        )
    }

    /** Pins current behaviour: a destination that is the modpacks directory itself may have an instance parent. */
    @Test
    fun theModpacksDirectoryItselfHasAnInstanceParent(@TempDir tmp: File) {
        val modpacks = File(tmp, "modpacks").apply { mkdirs() }
        val properties = mockk<ApiProperties>(relaxed = true)
        every { properties.modpacksDirectory } returns modpacks
        val own = ModpackManifestParser(properties, mockk<Utilities>(relaxed = true))

        Assertions.assertTrue(own.parentIsInstanceFolder(modpacks.absolutePath))
    }
}
