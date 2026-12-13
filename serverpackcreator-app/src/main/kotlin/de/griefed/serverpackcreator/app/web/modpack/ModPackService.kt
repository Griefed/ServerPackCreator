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
package de.griefed.serverpackcreator.app.web.modpack

import de.griefed.serverpackcreator.api.ApiProperties
import de.griefed.serverpackcreator.api.config.ConfigurationHandler
import de.griefed.serverpackcreator.api.config.ModpackSource
import de.griefed.serverpackcreator.api.config.PackConfig
import de.griefed.serverpackcreator.api.utilities.common.deleteQuietly
import de.griefed.serverpackcreator.app.web.serverpack.ServerPack
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackRepository
import de.griefed.serverpackcreator.app.web.serverpack.customizing.RunConfiguration
import de.griefed.serverpackcreator.app.web.storage.StorageException
import de.griefed.serverpackcreator.app.web.storage.StorageSystem
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.gridfs.GridFsOperations
import org.springframework.data.mongodb.gridfs.GridFsTemplate
import org.springframework.stereotype.Service
import org.springframework.web.multipart.MultipartFile
import java.io.File
import java.io.IOException
import java.nio.file.Path
import java.util.*

/**
 * Everything done to a modpack between upload and deletion: storing the archive, recognising a duplicate by
 * hash, deriving the API's `PackConfig` for a generation, and counting downloads.
 */
@Service
class ModPackService @Autowired constructor(
    private val modpackRepository: ModPackRepository,
    private val configurationHandler: ConfigurationHandler,
    private val modPackDownloadRepository: ModPackDownloadRepository,
    private val serverPackRepository: ServerPackRepository,
    gridFsTemplate: GridFsTemplate,
    gridFsOperations: GridFsOperations,
    apiProperties: ApiProperties,
) {
    private val rootLocation: Path = apiProperties.modpacksDirectory.toPath()
    private val storage: StorageSystem = StorageSystem(
        rootLocation,
        gridFsTemplate,
        gridFsOperations
    )

    /**
     * Increment the download counter for a given modpack entry in the database identified by the
     * database id.
     *
     * @author Griefed
     */
    fun updateDownloadStats(modPack: ModPack): Optional<ModPack> {
        val request = modpackRepository.findById(modPack.id!!)
        if (request.isPresent) {
            val pack = request.get()
            pack.downloads = pack.downloads!! + 1
            modPackDownloadRepository.save(ModPackDownload(modPack))
            return Optional.of(modpackRepository.save(pack))
        } else {
            return Optional.empty()
        }
    }

    /**
     * The already-stored modpack whose contents hash to [sha256], if there is one.
     *
     * This is how a re-upload is recognised, so it runs on every upload. Extracted from
     * [saveUploadedFile] to be testable on its own — that method also wants GridFS, a storage system
     * and the API's ConfigurationHandler, none of which duplicate-detection depends on.
     */
    fun existingUploadOf(sha256: String?): Optional<ModPack> =
        if (sha256 == null) {
            // A hash-less upload is not a duplicate of anything. Said explicitly because neither the
            // old in-memory comparison nor a `{sha256: null}` query would answer it that way: both
            // match stored documents whose own sha256 is unset, and the non-ZIP sources leave it so.
            Optional.empty()
        } else {
            modpackRepository.findFirstBySha256(sha256)
        }

    /**
     * Store the multipart-file to disk. If a match in SHA256 hashes is found, a [StorageException] is thrown to prevent
     * duplicates and save storage.
     *
     * @author Griefed
     */
    @Throws(StorageException::class)
    fun saveUploadedFile(file: MultipartFile): ModPack {
        val landed = storage.land(file).orElseThrow {
            StorageException("The modpack you uploaded could not be stored. Please try again.")
        }
        try {
            return saveLandedUpload(landed)
        } finally {
            // Always, including on the accepted path: the landing copy is a second full copy of the
            // archive, and leaving it made every upload wait on the 00:30 sweep to halve its own cost.
            landed.deleteQuietly()
        }
    }

    /**
     * Validate, de-duplicate and commit an upload already on disk under a landing copy's name, as [StorageSystem.land]
     * writes one. The caller owns [landed] and deletes it.
     */
    @Throws(StorageException::class)
    fun saveLandedUpload(landed: File): ModPack {
        rejectIfInvalid(landed)
        rejectIfDuplicate(storage.sha256Of(landed))

        val savedFile = storage.store(landed).orElseThrow {
            StorageException("The modpack you uploaded could not be stored. Please try again.")
        }
        val modpack = ModPack()
        modpack.status = ModPackStatus.QUEUED
        modpack.source = ModpackSource.ZIP
        modpack.fileID = savedFile.id
        modpack.sha256 = savedFile.sha256
        modpack.name = savedFile.originalName
        modpack.size = savedFile.size
        return modpackRepository.save(modpack)
    }

    /** Refuse an archive that is not a usable modpack, naming what was wrong with it. */
    @Throws(StorageException::class)
    private fun rejectIfInvalid(landed: File) {
        val check = configurationHandler.checkZipArchive(landed.toString())
        if (!check.allChecksPassed) {
            throw StorageException(
                "The modpack you uploaded did not pass validation: ${check.encounteredErrors.joinToString(",")}"
            )
        }
    }

    /** Refuse an archive already stored under the same hash, naming the modpack it matched. */
    @Throws(StorageException::class)
    private fun rejectIfDuplicate(sha256: String) {
        val duplicate = existingUploadOf(sha256)
        if (duplicate.isPresent) {
            val available = duplicate.get()
            throw StorageException(
                "Modpack already exists. Not storing. Match found with hash $sha256 in ${available.name} (${available.id})",
                available.id
            )
        }
    }

    /**
     * Save the provided modpack to the database. If the provided modpack already exists, it is updated.
     *
     * @author Griefed
     */
    fun saveModpack(modpack: ModPack): ModPack {
        return modpackRepository.save(modpack)
    }

    /**
     * Delete a stored file by its storage id — both copies of it.
     *
     * Exists for `FileCleanupSchedule`, which sweeps orphaned files off the filesystem and would
     * otherwise leave their GridFS twins behind: every stored file is written to both.
     */
    fun deleteStoredFile(fileID: String) {
        storage.delete(fileID)
    }

    /** One modpack by id, empty when there is none. */
    fun getModpack(id: String): Optional<ModPack> {
        return modpackRepository.findById(id)
    }

    /** Every modpack, newest first by default. */
    fun getModpacks(sort: Sort = Sort.by(Sort.Direction.DESC, "dateCreated")): List<ModPack> {
        return modpackRepository.findAll(sort)
    }

    /** One page of modpacks, as a `Page` so the caller learns the total. */
    fun getModpacks(sizedPage: PageRequest, sort: Sort = Sort.by(Sort.Direction.DESC, "dateCreated")): Page<ModPack> {
        return modpackRepository.findAll(sizedPage.withSort(sort))
    }

    /** The modpack a server pack was generated from, by the server pack's id. */
    fun getByServerPack(id: String): Optional<ModPack> {
        val serverPack = serverPackRepository.findById(id)
        return if (serverPack.isPresent) {
            getByServerPack(serverPack.get())
        } else {
            Optional.empty()
        }
    }

    /** The same lookup when the caller already holds the server pack. */
    fun getByServerPack(serverPack: ServerPack): Optional<ModPack> {
        return modpackRepository.findByServerPacksContains(serverPack)
    }

    /**
     * Build the API-level `PackConfig` a generation runs with, by combining the stored modpack with a run
     * configuration. This is the bridge between the web module's entities and `-api`'s own configuration type.
     */
    fun getPackConfigForModpack(modpack: ModPack, runConfiguration: RunConfiguration): PackConfig {
        val packConfig = PackConfig()
        packConfig.modpackDir = rootLocation.resolve("${modpack.fileID}.zip").normalize().toFile().absolutePath
        packConfig.setClientMods(runConfiguration.clientMods.toMutableList())
        packConfig.setModsWhitelist(runConfiguration.whitelistedMods.toMutableList())
        if (modpack.status == ModPackStatus.GENERATING) {
            packConfig.inclusions.addAll(configurationHandler.suggestInclusions(packConfig.modpackDir))
        }
        packConfig.minecraftVersion = runConfiguration.minecraftVersion
        packConfig.modloader = runConfiguration.modloader
        packConfig.modloaderVersion = runConfiguration.modloaderVersion
        packConfig.javaArgs = runConfiguration.startArgs.joinToString(" ")
        packConfig.isZipCreationDesired = true
        return packConfig
    }

    /**
     * Delete a modpack and its stored archive — both copies of it, filesystem and GridFS.
     *
     * Not the server packs generated from it, despite what this said before. Their rows and archives
     * survive and stay downloadable; only the `@DBRef` list linking them to this modpack goes, so
     * `getByServerPack` stops resolving for them.
     */
    fun deleteModpack(id: String) {
        val modpack = modpackRepository.findById(id)
        if (modpack.isPresent) {
            modpackRepository.deleteById(id)
            if (modpack.get().fileID != null) {
                storage.delete(modpack.get().fileID!!)
            }
        }
    }

    /**
     * Retrieve the archive of a previously uploaded modpack.
     *
     * Returns the modpack-zip, wrapped in an [Optional].
     *
     * @throws IOException If an I/O error occurs writing to or creating the file.
     * @throws IllegalArgumentException If the modpack doesn't have data to export.
     * @author Griefed
     */
    @Throws(IOException::class, IllegalArgumentException::class)
    fun getModPackArchive(modPack: ModPack): Optional<File> {
        return storage.load(modPack.fileID!!)
    }
}