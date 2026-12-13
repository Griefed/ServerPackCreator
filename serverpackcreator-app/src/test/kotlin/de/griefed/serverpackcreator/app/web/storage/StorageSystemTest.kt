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
package de.griefed.serverpackcreator.app.web.storage

import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import com.mongodb.client.gridfs.model.GridFSFile
import org.bson.types.ObjectId
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.data.mongodb.gridfs.GridFsOperations
import org.springframework.data.mongodb.gridfs.GridFsResource
import org.springframework.data.mongodb.gridfs.GridFsTemplate
import org.springframework.mock.web.MockMultipartFile
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Path
import java.util.Optional
import java.security.MessageDigest
import kotlin.io.path.createDirectories
import kotlin.io.path.listDirectoryEntries

/**
 * Characterization of [StorageSystem] — the seam the web layer stores through. Pins where an upload
 * lands, what reaches GridFS, and what a delete does and does not remove.
 */
class StorageSystemTest {

    @TempDir
    lateinit var tempDir: Path

    private val objectId = ObjectId("651f3c0e9a1b2c3d4e5f6071")
    private val gridFsTemplate: GridFsTemplate = mockk()
    private val gridFsOperations: GridFsOperations = mockk()

    private fun storageRoot(): Path = tempDir.resolve("modpacks").also { it.createDirectories() }

    private fun storageSystem(root: Path): StorageSystem {
        every { gridFsTemplate.store(any<InputStream>(), any<String>(), any<Any>()) } returns objectId
        return StorageSystem(
            FileSystemStorageService(root, MessageDigest.getInstance("SHA-256")),
            gridFsTemplate,
            gridFsOperations
        )
    }

    @Test
    fun landingAnUploadWritesOnlyTheLandingCopy() {
        // Landing is deliberately not committing: nothing durable exists until store() is called, so a
        // caller can validate the archive first and walk away without having written to GridFS.
        val root = storageRoot()
        val upload = MockMultipartFile("file", "All The Mods 9.zip", "application/zip", ByteArray(64) { 3 })

        val landed = storageSystem(root).land(upload).get()

        val names = root.listDirectoryEntries().map { it.fileName.toString() }
        Assertions.assertEquals(1, names.size)
        Assertions.assertTrue(landed.name.endsWith("-orig-All The Mods 9.zip"), landed.name)
        verify(exactly = 0) { gridFsTemplate.store(any<InputStream>(), any<String>(), any<Any>()) }
    }

    @Test
    fun committingALandedUploadNamesTheArchiveAfterTheMintedIdAndKeepsTheDisplayName() {
        val root = storageRoot()
        val storage = storageSystem(root)
        val landed = storage.land(
            MockMultipartFile("file", "All The Mods 9.zip", "application/zip", ByteArray(64) { 3 })
        ).get()

        val saved = storage.store(landed).get()

        Assertions.assertEquals("651f3c0e9a1b2c3d4e5f6071.zip", saved.file.fileName.toString())
        Assertions.assertEquals("All The Mods 9.zip", saved.originalName)
    }

    @Test
    fun committingWritesAFullCopyIntoGridFsAsWellAsToDisk() {
        // The object id GridFS mints is what names the file on disk, so the database write is not
        // optional: every committed byte exists twice, which is why delete has to reclaim both.
        val storage = storageSystem(storageRoot())
        val landed = storage.land(MockMultipartFile("file", "pack.zip", "application/zip", ByteArray(8))).get()

        storage.store(landed)

        verify(exactly = 1) { gridFsTemplate.store(any<InputStream>(), any<String>(), any<Any>()) }
    }

    @Test
    fun deletingRemovesBothCopiesOfTheFile() {
        // Every stored file exists twice -- on disk and in GridFS -- so a delete that reclaims one of
        // them leaves the database growing without bound, including for uploads that were rejected.
        val root = storageRoot()
        val storage = storageSystem(root)
        every { gridFsTemplate.delete(any()) } returns Unit
        storage.store(storage.land(MockMultipartFile("file", "pack.zip", "application/zip", ByteArray(8))).get())

        storage.delete(objectId.toString())

        Assertions.assertFalse(root.resolve("$objectId.zip").toFile().exists())
        verify(exactly = 1) { gridFsTemplate.delete(any()) }
    }

    /**
     * The GridFS fallback is on the download route: it runs when the filesystem copy is gone, inside the
     * request, before a single byte reaches the client. It copied the archive out of the database and
     * then read the whole thing a second time to SHA-256 it -- a hash `cacheFile` discards, since all it
     * takes from the result is the path. On a multi-gigabyte pack that is an entire extra pass over the
     * file that nobody ever asked a question of.
     */
    @Test
    fun recoveringAnArchiveFromGridFsDoesNotHashItOnTheWayOut() {
        val root = storageRoot()
        val fileSystem = spyk(FileSystemStorageService(root, MessageDigest.getInstance("SHA-256")))
        val gridFsFile: GridFSFile = mockk()
        val resource: GridFsResource = mockk()
        every { gridFsFile.objectId } returns objectId
        every { gridFsFile.filename } returns "All The Mods 9.zip"
        every { resource.inputStream } returns ByteArray(64) { 9 }.inputStream()
        every { gridFsTemplate.findOne(any()) } returns gridFsFile
        every { gridFsOperations.getResource(gridFsFile) } returns resource
        val storage = StorageSystem(fileSystem, gridFsTemplate, gridFsOperations)

        val recovered = storage.load(objectId.toString())

        Assertions.assertTrue(recovered.isPresent, "the archive must still be recovered from GridFS")
        Assertions.assertArrayEquals(ByteArray(64) { 9 }, recovered.get().readBytes())
        verify(exactly = 0) { fileSystem.sha256Of(any()) }
    }

    @Test
    fun loadReturnsTheArchiveWhenItIsOnDisk() {
        val root = storageRoot()
        val storage = storageSystem(root)
        storage.store(storage.land(MockMultipartFile("file", "pack.zip", "application/zip", ByteArray(8))).get())

        Assertions.assertTrue(storage.load(objectId.toString()).isPresent)
    }

    @Test
    fun anUploadWhoseFilenameCarriesPathSegmentsStaysInsideTheStorageRoot() {
        // getOriginalFilename() is whatever the client put in Content-Disposition; Spring passes it
        // through verbatim, separators included. Nothing here checks it -- the only reason a traversal
        // does not land outside the root today is that "<millis>-orig-" concatenates without a
        // separator, so the first path component is a directory name that does not exist.
        val root = storageRoot()
        val upload = MockMultipartFile("file", "../../../escaped.zip", "application/zip", ByteArray(16) { 5 })

        val landed = storageSystem(root).land(upload)

        Assertions.assertTrue(landed.isPresent, "a hostile filename must not fail the upload outright")
        Assertions.assertTrue(
            landed.get().toPath().toAbsolutePath().normalize().startsWith(root.toAbsolutePath().normalize()),
            "stored outside the root: ${landed.get()}"
        )
        Assertions.assertFalse(
            tempDir.resolve("escaped.zip").toFile().exists(),
            "a file escaped the storage root"
        )
    }

    @Test
    fun anUploadWhoseFilenameCarriesPathSegmentsKeepsOnlyItsBaseNameForDisplay() {
        val storage = storageSystem(storageRoot())
        val landed = storage.land(
            MockMultipartFile("file", "../../../escaped.zip", "application/zip", ByteArray(16))
        ).get()

        Assertions.assertEquals("escaped.zip", storage.store(landed).get().originalName)
    }

    @Test
    fun anUploadThatCannotBeWrittenIsReportedAsAnEmptyResultRatherThanThrowing() {
        // ModPackController catches StorageException only, so anything else escaping land() reaches the
        // caller as an unhandled 500.
        //
        // The failure is produced by making the storage ROOT a regular file, not by a hostile filename.
        // This guard used to send "sub/dir/pack.zip" and rely on transferTo failing on the unsanitised
        // path -- which it did, until the fix it guards reduced that name to "pack.zip" and the write
        // started succeeding. It then asserted assertDoesNotThrow against a call that simply worked, and
        // said so in a comment. A fixture that stops reproducing its own condition is worse than no
        // guard, because it reads like coverage.
        val root = tempDir.resolve("notADirectory").also { it.toFile().writeText("occupied") }
        val upload = MockMultipartFile("file", "pack.zip", "application/zip", ByteArray(16))

        val landed = Assertions.assertDoesNotThrow<Optional<File>> { storageSystem(root).land(upload) }

        Assertions.assertTrue(landed.isEmpty, "an unwritable root must report empty, not partial success")
    }

    /**
     * A landing that fails after writing part of the file deletes what it wrote: the quarantine an upload lands in is
     * emptied only at startup, so a partial file would otherwise stay until a restart.
     */
    @Test
    fun aLandingThatFailsPartWayLeavesNoPartialFile() {
        val root = storageRoot()
        val upload = object : MockMultipartFile("file", "pack.zip", "application/zip", ByteArray(16)) {
            override fun transferTo(dest: File) {
                dest.writeText("half an archive")
                throw IOException("No space left on device")
            }
        }

        val landed = storageSystem(root).land(upload, root)

        Assertions.assertTrue(landed.isEmpty)
        Assertions.assertEquals(emptyList<Path>(), root.listDirectoryEntries(), "A partial landing was left behind")
    }

    /** Uploads of one name landed at the same moment never share a file, so one never replaces or deletes another. */
    @Test
    fun uploadsOfOneNameLandedAtOnceNeverShareAFile() {
        val root = storageRoot()
        val storage = storageSystem(root)
        val upload = MockMultipartFile("file", "pack.zip", "application/zip", ByteArray(16))

        val names = (1..200).map { storage.land(upload, root).get().name }

        Assertions.assertEquals(200, names.toSet().size, "Uploads of one name landed in the same millisecond shared a file")
        Assertions.assertEquals(200, root.listDirectoryEntries().size)
    }

    /**
     * A name longer than a file name may be is cut down, keeping its extension, so the upload lands instead of failing,
     * and the display name read back from the landing copy is the shortened one.
     */
    @Test
    fun anOverLongNameIsShortenedToFitAndKeepsItsExtension() {
        val root = storageRoot()
        val storage = storageSystem(root)
        val upload = MockMultipartFile("file", "ä".repeat(200) + ".zip", "application/zip", ByteArray(16))

        val landed = storage.land(upload, root)

        Assertions.assertTrue(landed.isPresent, "An over-long name failed the landing")
        val displayName = storage.store(landed.get()).get().originalName
        Assertions.assertTrue(displayName.endsWith(".zip"), displayName)
        Assertions.assertTrue(displayName.startsWith("ää"), displayName)
        Assertions.assertTrue(displayName.toByteArray(Charsets.UTF_8).size <= 150, "${displayName.length} characters")
    }

    /** A control character in the client's name, which no file name may hold everywhere, is left out of it. */
    @Test
    fun aControlCharacterInTheNameIsLeftOut() {
        val root = storageRoot()
        val storage = storageSystem(root)
        val upload = MockMultipartFile("file", "pa\u0000ck\u0007.zip", "application/zip", ByteArray(16))

        val landed = storage.land(upload, root)

        Assertions.assertEquals("pack.zip", storage.store(landed.get()).get().originalName)
    }
}
