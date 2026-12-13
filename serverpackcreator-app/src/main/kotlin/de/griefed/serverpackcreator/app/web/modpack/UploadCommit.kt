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

import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceGate
import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceRefusal
import de.griefed.serverpackcreator.app.web.serverpack.runconfiguration.RunConfigurationService
import de.griefed.serverpackcreator.app.web.storage.StorageException
import de.griefed.serverpackcreator.app.web.task.TaskDetail
import de.griefed.serverpackcreator.app.web.task.TaskExecutionServiceImpl
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Service
import org.springframework.util.MimeTypeUtils
import java.io.File

/**
 * Stores an upload that may be kept and queues its server pack's generation, inside the maintenance gate's write
 * section: refused with 503 while maintenance runs. A hash-identical upload is answered with the modpack it matched
 * rather than stored twice.
 */
@Service
class UploadCommit @Autowired constructor(
    private val modpackService: ModPackService,
    private val runConfigurationService: RunConfigurationService,
    private val taskExecutionService: TaskExecutionServiceImpl,
    private val maintenanceGate: MaintenanceGate
) {

    /** The answer for storing [landed], an upload on disk under a landing copy's name, generated as [form] says. */
    fun commit(landed: File, form: UploadForm): ResponseEntity<ZipResponse> =
        maintenanceGate.runUnlessClosed { store(landed, form) } ?: MaintenanceRefusal.entity()

    private fun store(landed: File, form: UploadForm): ResponseEntity<ZipResponse> {
        val runConfig = runConfigurationService.createRunConfig(
            form.minecraftVersion, form.modloader, form.modloaderVersion, form.startArgs, form.clientMods,
            form.whiteListMods
        )
        return try {
            val modpack = modpackService.saveLandedUpload(landed)
            val taskDetail = TaskDetail(modpack)
            taskDetail.runConfiguration = runConfig
            taskExecutionService.submitTaskInQueue(taskDetail)
            ResponseEntity.ok().header(HttpHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON_VALUE).body(
                ZipResponse(
                    message = "File is being stored and will be queued for checks.",
                    success = true,
                    modPackId = modpack.id,
                    runConfigId = taskDetail.runConfiguration?.id,
                    serverPackId = null,
                    status = ModPackStatus.QUEUED
                )
            )
        } catch (ex: StorageException) {
            ResponseEntity.badRequest().header(HttpHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON_VALUE).body(
                ZipResponse(
                    message = ex.message ?: "The modpack you uploaded could not be stored.",
                    success = false,
                    // ex.id, not ex.id.toString(): the validation-failure path uses the single-argument
                    // constructor, so id is null, and toString() turns that into the *string* "null" --
                    // which passes the SPA's `!== null` check and sends the user off to regenerate a
                    // modpack whose id is literally "null".
                    modPackId = ex.id,
                    runConfigId = runConfig.id,
                    serverPackId = null,
                    status = ModPackStatus.ERROR
                )
            )
        }
    }
}
