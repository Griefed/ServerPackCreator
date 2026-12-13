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

import org.apache.logging.log4j.kotlin.cachedLoggerOf
import org.springframework.data.mongodb.gridfs.GridFsOperations
import org.springframework.data.mongodb.gridfs.GridFsTemplate
import org.springframework.web.multipart.MultipartFile
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.*

/**
 * The storage seam the web layer talks to. Delegates to [FileSystemStorageService] for the bytes while keeping
 * the GridFS collaborators around, which is what lets an installation still holding files in the database be
 * migrated onto the filesystem.
 */
class StorageSystem(
    private val fsStorageService: FileSystemStorageService,
    gridFsTemplate: GridFsTemplate,
    gridFsOperations: GridFsOperations
) {
    private val log by lazy { cachedLoggerOf(this.javaClass) }
    private val dbStorageService = DatabaseStorageService(gridFsTemplate, gridFsOperations)

    constructor(
        rootLocation: Path,
        messageDigest: MessageDigest,
        gridFsTemplate: GridFsTemplate,
        gridFsOperations: GridFsOperations
    ) : this(FileSystemStorageService(rootLocation, messageDigest), gridFsTemplate, gridFsOperations)

    constructor(
        rootLocation: Path,
        gridFsTemplate: GridFsTemplate,
        gridFsOperations: GridFsOperations
    ) : this(
        FileSystemStorageService(rootLocation),
        gridFsTemplate,
        gridFsOperations
    )

    /**
     * Land an upload in [directory], the storage root unless the upload is to wait elsewhere for its scan, **without**
     * committing it, so it can be scanned, validated and hashed before anything durable is written.
     *
     * The caller owns the returned file and must delete it. Committing is [store]; nothing here reaches
     * GridFS or the archive's final name, which is the point — committing first would cost a rejected
     * upload all three writes, and the GridFS one could never be reclaimed because the sweep works back
     * from ModPack rows.
     */
    fun land(file: MultipartFile, directory: Path = fsStorageService.rootLocation): Optional<File> {
        val uploadName = landingName(file)
        val root = directory.toAbsolutePath().normalize()
        // Unique per landing: an upload waits minutes for its scan, and its task deletes its file when it ends, so two
        // uploads of one name sharing a path would replace and then delete each other's file.
        val destination = root.resolve("${System.currentTimeMillis()}-${UUID.randomUUID()}-orig-$uploadName").normalize()
        if (destination.parent != root) {
            // Belt and braces. landingName already reduces the client's string to a base name, so this
            // cannot trigger today; it is here because the thing it guards is an arbitrary path built
            // from a request, and the same check already sits on the internal path in FileSystemStorageService.
            log.error("Refusing to store an upload outside $root.")
            return Optional.empty()
        }
        // A failed write is answered here rather than thrown, and leaves nothing behind: the quarantine is emptied only at
        // startup.
        return try {
            file.transferTo(destination.toFile())
            Optional.of(destination.toFile())
        } catch (failure: IOException) {
            log.error("Could not store the uploaded file $uploadName.", failure)
            discard(destination)
            Optional.empty()
        } catch (failure: IllegalStateException) {
            // The other half of MultipartFile.transferTo's contract: the part has already been moved.
            log.error("The upload $uploadName was no longer available to store.", failure)
            discard(destination)
            Optional.empty()
        }
    }

    /**
     * The name an upload is landed under: the base name of what the client sent, never a path.
     *
     * `MultipartFile.getOriginalFilename()` is whatever the caller put in `Content-Disposition`, and
     * Spring hands it over verbatim — separators included. Before this, the only thing keeping a
     * `../../../` out of the resulting path was that `"-orig-"` concatenates without a separator, so
     * the first component became a directory name that happens not to exist. That is an accident of
     * string concatenation, not a check, and it stops holding the moment the prefix changes.
     */
    private fun landingName(file: MultipartFile): String {
        val candidate = file.originalFilename ?: file.name
        val baseName = candidate.replace('\\', '/').substringAfterLast('/').filterNot { it.isISOControl() }.trim()
        return fitted(baseName.ifBlank { file.name.ifBlank { "upload" } })
    }

    /**
     * [name] cut to at most [MAX_NAME_BYTES] UTF-8 bytes, keeping a short extension, so that the landing name with its
     * prefix stays within the 255 bytes most filesystems allow a file name.
     */
    private fun fitted(name: String): String {
        if (name.toByteArray(Charsets.UTF_8).size <= MAX_NAME_BYTES) {
            return name
        }
        val extension = name.substringAfterLast('.', "").takeIf { it.isNotEmpty() && it.length <= 8 }?.let { ".$it" } ?: ""
        val stem = name.removeSuffix(extension)
        val budget = MAX_NAME_BYTES - extension.toByteArray(Charsets.UTF_8).size
        var end = 0
        var used = 0
        while (end < stem.length) {
            val codePoint = stem.codePointAt(end)
            val size = String(Character.toChars(codePoint)).toByteArray(Charsets.UTF_8).size
            if (used + size > budget) {
                break
            }
            used += size
            end += Character.charCount(codePoint)
        }
        return stem.substring(0, end) + extension
    }

    /** Delete what a failed landing wrote to [partial], if anything. */
    private fun discard(partial: Path) {
        try {
            Files.deleteIfExists(partial)
        } catch (failure: IOException) {
            log.error("Could not delete the partly written upload $partial.", failure)
        }
    }

    /** The SHA-256 of a file, for a caller that needs it before deciding whether to keep the file. */
    fun sha256Of(file: File): String = fsStorageService.sha256Of(file)

    /** Store a file already on disk, for a generated archive rather than an upload. */
    fun store(file: File): Optional<SavedFile> {
        val id = dbStorageService.store(file)
        return fsStorageService.store(file, id.toString())
    }

    /** The stored file for an id, empty when there is none. */
    fun load(id: String): Optional<File> {
        val fileSys = fsStorageService.load(id)
        if (fileSys.isPresent) {
            return fileSys
        }
        val mongoFile = cacheFile(id)
        if (mongoFile.isPresent) {
            return mongoFile
        }
        log.error("File with ID $id could not be found.")
        return Optional.empty()
    }

    private fun cacheFile(id: String): Optional<File> {
        val mongoPair = dbStorageService.load(id)
        if (mongoPair.isEmpty) {
            return Optional.empty()
        }
        return fsStorageService.cache(mongoPair.get().first, mongoPair.get().second).map { it.toFile() }
    }

    /**
     * Delete one stored file — from the filesystem *and* from GridFS.
     *
     * Every file is written to both, so reclaiming only one of them left the database growing without
     * bound, including for uploads that were rejected before a ModPack row ever existed.
     */
    fun delete(id: String) {
        fsStorageService.delete(id)
        dbStorageService.delete(id)
    }

    /** Delete everything stored. For the cleanup schedule, not for a request. */
    @Suppress("unused")
    fun deleteAll() {
        fsStorageService.deleteAll()
    }

    private companion object {
        /** The most UTF-8 bytes of the client's file name a landing name keeps. */
        const val MAX_NAME_BYTES = 150
    }
}
