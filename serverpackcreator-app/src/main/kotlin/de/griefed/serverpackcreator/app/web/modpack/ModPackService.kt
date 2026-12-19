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

import de.griefed.serverpackcreator.app.web.Paging
import de.griefed.serverpackcreator.app.web.Rows
import de.griefed.serverpackcreator.app.web.Scroll
import de.griefed.serverpackcreator.api.ApiProperties
import de.griefed.serverpackcreator.api.config.ConfigurationHandler
import de.griefed.serverpackcreator.api.config.ModpackSource
import de.griefed.serverpackcreator.api.config.PackConfig
import de.griefed.serverpackcreator.app.web.serverpack.ServerPack
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackRepository
import de.griefed.serverpackcreator.app.web.serverpack.customizing.RunConfiguration
import de.griefed.serverpackcreator.app.web.storage.StorageException
import de.griefed.serverpackcreator.app.web.storage.StorageSystem
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.FindAndModifyOptions
import org.springframework.data.mongodb.core.MongoOperations
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update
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
    private val mongoOperations: MongoOperations,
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
     * Count one download of [modPack] and record it, answering the counted modpack; empty when it is no longer stored.
     * The count is one atomic increment that never inserts, so concurrent downloads are all counted and a modpack
     * deleted meanwhile, by a reset say, stays deleted.
     */
    fun updateDownloadStats(modPack: ModPack): Optional<ModPack> {
        val counted = mongoOperations.findAndModify(
            Query.query(Criteria.where("id").`is`(modPack.id)), Update().inc("downloads", 1),
            FindAndModifyOptions.options().returnNew(true), ModPack::class.java
        ) ?: return Optional.empty()
        modPackDownloadRepository.save(ModPackDownload(counted))
        return Optional.of(counted)
    }

    /**
     * The already-stored modpack whose contents hash to [sha256], if there is one.
     *
     * This is how a re-upload is recognised, so it runs on every upload. Extracted from
     * [saveLandedUpload] to be testable on its own — that method also wants GridFS, a storage system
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
     * Land [file] in [directory] under a landing copy's name, as [saveLandedUpload] takes it; empty when it cannot be
     * written.
     */
    fun landUpload(file: MultipartFile, directory: Path): Optional<File> = storage.land(file, directory)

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
     * Write what a generation step found out about [modpack]: its status, the project it turned out to be once a check
     * found one, and [serverPack] once one was generated. Field by field rather than the whole document, so what was
     * written since [modpack] was read is kept: a download counted, another build's server pack, the project another
     * build's check found. A modpack deleted meanwhile stays deleted, and the answer is whether it was still there.
     */
    fun recordProgress(modpack: ModPack, serverPack: ServerPack? = null): Boolean {
        val update = Update().set("status", modpack.status)
        if (modpack.projectID.isNotEmpty() && modpack.versionID.isNotEmpty()) {
            update.set("projectID", modpack.projectID).set("versionID", modpack.versionID).set("source", modpack.source)
        }
        serverPack?.let { generated -> update.addToSet("serverPacks", generated) }
        return mongoOperations.updateFirst(Query.query(Criteria.where("id").`is`(modpack.id)), update, ModPack::class.java)
            .matchedCount > 0
    }

    /** Take [serverPack] off the server packs of the modpack [modpackId] names, field by field as [recordProgress] writes. */
    fun removeServerPack(modpackId: String, serverPack: ServerPack) {
        mongoOperations.updateFirst(
            Query.query(Criteria.where("id").`is`(modpackId)),
            Update().pull("serverPacks", serverPack),
            ModPack::class.java
        )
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

    /** One window of the modpacks, as [scroll] names it. */
    fun getModpackPage(scroll: Scroll): Rows<ModPack> = Paging.read(mongoOperations, ModPack::class.java, null, scroll)

    /** The order modpacks are listed in. */
    companion object {
        /** Newest first, ties broken by id so that neighbouring pages neither overlap nor skip a row. */
        val ORDER: Sort = Sort.by(Sort.Direction.DESC, "dateCreated").and(Sort.by(Sort.Direction.DESC, "id"))
    }
}
