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
package de.griefed.serverpackcreator.app.web.serverpack

import de.griefed.serverpackcreator.app.web.Paging
import de.griefed.serverpackcreator.app.web.Rows
import de.griefed.serverpackcreator.app.web.Scroll
import de.griefed.serverpackcreator.api.ApiProperties
import de.griefed.serverpackcreator.app.web.storage.SavedFile
import de.griefed.serverpackcreator.app.web.storage.StorageSystem
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.FindAndModifyOptions
import org.springframework.data.mongodb.core.MongoOperations
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update
import org.springframework.data.mongodb.gridfs.GridFsOperations
import org.springframework.data.mongodb.gridfs.GridFsTemplate
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Service
import java.io.File
import java.nio.file.Path
import java.security.MessageDigest
import java.util.*

/**
 * Class revolving around with server packs, like downloading, retrieving, deleting, voting etc.
 *
 * @author Griefed
 */
@Service
class ServerPackService @Autowired constructor(
    private val serverPackRepository: ServerPackRepository,
    private val serverPackDownloadRepository: ServerPackDownloadRepository,
    private val mongoOperations: MongoOperations,
    gridFsTemplate: GridFsTemplate,
    gridFsOperations: GridFsOperations,
    messageDigestInstance: MessageDigest,
    apiProperties: ApiProperties
) {
    private val rootLocation: Path = apiProperties.serverPacksDirectory.toPath()
    private val storage: StorageSystem = StorageSystem(
        rootLocation,
        messageDigestInstance,
        gridFsTemplate,
        gridFsOperations
    )

    /** One server pack by id, empty when there is none. */
    fun getServerPack(id: String): Optional<ServerPack> {
        return serverPackRepository.findById(id)
    }

    /**
     * Count one download of the server pack with [id] and record it, answering the counted pack; empty when there is
     * none. The count is one atomic increment that never inserts, so concurrent downloads are all counted and a pack
     * deleted meanwhile, by a reset say, stays deleted.
     */
    fun updateDownloadStats(id: String): Optional<ServerPack> {
        val counted = mongoOperations.findAndModify(
            byId(id), Update().inc("downloads", 1), FindAndModifyOptions.options().returnNew(true), ServerPack::class.java
        ) ?: return Optional.empty()
        serverPackDownloadRepository.save(ServerPackDownload(counted))
        return Optional.of(counted)
    }

    /**
     * Up- or downvote the server pack with [id]: 200 when the vote counted, 400 for a [vote] that is neither `up` nor
     * `down`, 404 when there is no such pack. Like a download, a vote is one atomic increment that never inserts.
     */
    fun voteForServerPack(id: String, vote: String): ResponseEntity<Any> {
        val change = when {
            vote.equals("up", ignoreCase = true) -> 1
            vote.equals("down", ignoreCase = true) -> -1
            mongoOperations.exists(byId(id), ServerPack::class.java) -> return ResponseEntity.badRequest().build()
            else -> return ResponseEntity.notFound().build()
        }
        val counted = mongoOperations.updateFirst(byId(id), Update().inc("confirmedWorking", change), ServerPack::class.java)
        return if (counted.matchedCount > 0) ResponseEntity.ok().build() else ResponseEntity.notFound().build()
    }

    private fun byId(id: String): Query = Query.query(Criteria.where("id").`is`(id))

    /** Every server pack, newest first by default. */
    fun getServerPacks(sort: Sort = Sort.by(Sort.Direction.DESC, "dateCreated")): List<ServerPack> {
        return serverPackRepository.findAll(sort)
    }

    /**
     * Save a server pack to the database.
     *
     * @author Griefed
     */
    fun saveServerPack(serverPack: ServerPack) {
        serverPackRepository.save(serverPack)
    }

    /**
     * Move the specified file to a new one which will receive a new filename based on the current time in milliseconds.
     * This is done to prevent clashes in case a server pack is generated from an existing modpack, using a new
     * [de.griefed.serverpackcreator.app.web.serverpack.customizing.RunConfiguration].
     *
     * @author Griefed
     */
    fun storeServerPackFile(file: File): SavedFile {
        return storage.store(file).get()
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

    /**
     * Deletes a server pack with the given id.
     *
     * [serverPack] — The serverpack to delete.
     *
     * @author Griefed
     */
    @Suppress("unused")
    fun deleteServerPack(serverPack: ServerPack) {
        serverPackRepository.deleteById(serverPack.id!!)
    }

    /** Delete a server pack by id, **and** its stored archive. The id overload is the one that cleans up disk. */
    @Suppress("unused")
    fun deleteServerPack(id: String) {
        val serverPack = serverPackRepository.findById(id)
        if (serverPack.isPresent) {
            serverPackRepository.deleteById(id)
            storage.delete(serverPack.get().fileID!!)
        }
    }

    /**
     * Get the ZIP-archive of a server pack.
     *
     * [serverPack] — The serverpack to be stored to disk from the database. Returns the modpack-file, wrapped in
     * an [Optional].
     *
     * @author Griefed
     */
    fun getServerPackArchive(serverPack: ServerPack): Optional<File> {
        return storage.load(serverPack.fileID!!)
    }

    /** One server pack by id, for a read-only view — identical to [getServerPack] but named for the call site that only displays it. */
    @Suppress("unused")
    fun getServerPackView(id: String): Optional<ServerPack> {
        return serverPackRepository.findById(id)
    }

    /** One window of the server packs, as [scroll] names it. */
    fun getServerPackPage(scroll: Scroll): Rows<ServerPack> =
        Paging.read(mongoOperations, ServerPack::class.java, null, scroll)

    /** The order server packs are listed in. */
    companion object {
        /** Newest first, ties broken by id so that neighbouring pages neither overlap nor skip a row. */
        val ORDER: Sort = Sort.by(Sort.Direction.DESC, "dateCreated").and(Sort.by(Sort.Direction.DESC, "id"))
    }
}
