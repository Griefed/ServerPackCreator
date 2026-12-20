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

import de.griefed.serverpackcreator.app.web.DownloadCount
import de.griefed.serverpackcreator.app.web.DownloadDisposition
import de.griefed.serverpackcreator.app.web.PagedList
import de.griefed.serverpackcreator.app.web.Paging
import de.griefed.serverpackcreator.app.web.generation.GenerationLimitRefusal
import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceGate
import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceRefusal
import de.griefed.serverpackcreator.app.web.scan.UploadIntake
import de.griefed.serverpackcreator.app.web.serverpack.runconfiguration.RunConfigurationService
import de.griefed.serverpackcreator.app.web.serverpack.ServerPack
import de.griefed.serverpackcreator.app.web.task.QueueAdmission
import de.griefed.serverpackcreator.app.web.task.TaskDetail
import de.griefed.serverpackcreator.app.web.task.TaskExecutionServiceImpl
import jakarta.servlet.http.HttpServletRequest
import org.apache.logging.log4j.kotlin.cachedLoggerOf
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.core.io.FileSystemResource
import org.springframework.core.io.Resource
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.util.MimeTypeUtils
import org.springframework.web.bind.annotation.*
import org.springframework.web.multipart.MultipartFile

/**
 * The modpack half of the public v2 API: upload an archive and follow it through its scan, ask for a server pack to be
 * generated from it, and read back what exists. Delegates to `ModPackService` and the [UploadIntake]; the scan and the
 * generation run in the background, not here.
 */
@RestController
@CrossOrigin(origins = ["*"], exposedHeaders = [Paging.TOTAL_COUNT_HEADER, Paging.LINK_HEADER])
@RequestMapping("/api/v2/modpacks")
@Suppress("unused")
class ModPackController @Autowired constructor(
    private val modpackService: ModPackService,
    private val runConfigurationService: RunConfigurationService,
    private val taskExecutionServiceImpl: TaskExecutionServiceImpl,
    private val maintenanceGate: MaintenanceGate,
    private val uploadIntake: UploadIntake
) {
    private val log by lazy { cachedLoggerOf(this.javaClass) }

    /** The answers this controller gives in words a client may match. */
    companion object {
        /** Why a generation request for a build already queued or being generated was refused. */
        const val ALREADY_QUEUED_MESSAGE =
            "This modpack is already queued or being generated with this configuration. Wait for it to finish."
    }

    /** Serve one modpack's archive, counting the download when the request starts one ([DownloadCount]). */
    @GetMapping("/download/{id:[0-9a-zA-Z]+}", produces = ["application/zip"])
    @ResponseBody
    fun downloadModpack(
        @PathVariable id: String,
        @RequestHeader(HttpHeaders.RANGE, required = false) range: String? = null,
        method: HttpMethod = HttpMethod.GET
    ): ResponseEntity<Resource> {
        val modpack = modpackService.getModpack(id)
        if (modpack.isEmpty) {
            log.warn("Modpack with ID $id not found")
            return ResponseEntity.notFound().build()
        }
        val modpackArchive = modpackService.getModPackArchive(modpack.get())
        if (modpackArchive.isEmpty) {
            log.warn("No archive found for modpack with ID $id")
            return ResponseEntity.notFound().build()
        }
        if (DownloadCount.isNewDownload(method, range, modpackArchive.get().length())) {
            modpackService.updateDownloadStats(modpack.get())
        }
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType("application/zip"))
            // Built rather than interpolated: the name is the upload's own filename, kept verbatim, so a
            // quote in it closes the value early and a semicolon appends a parameter. DownloadDisposition
            // escapes it per RFC 6266 and encodes a non-ASCII name per RFC 5987.
            .header(
                HttpHeaders.CONTENT_DISPOSITION,
                DownloadDisposition.attachment(modpack.get().name)
            )
            .contentLength(modpackArchive.get().length())
            .body(FileSystemResource(modpackArchive.get()))
    }

    /**
     * Accept an uploaded archive: 202 with an upload id at once, while the virus scan and the storing run in the
     * background, under the client's address as the container resolved it. What the upload came to, stored or refused
     * and why, is read from [uploadProgress]. A form that names no archive or no version is refused with 400 here.
     */
    @PostMapping(
        "/upload",
        consumes = [MediaType.MULTIPART_FORM_DATA_VALUE],
        produces = [MediaType.APPLICATION_JSON_VALUE]
    )
    @ResponseBody
    fun uploadModPack(
        @RequestParam("file") file: MultipartFile,
        @RequestParam("minecraftVersion") minecraftVersion: String,
        @RequestParam("modloader") modloader: String,
        @RequestParam("modloaderVersion") modloaderVersion: String,
        @RequestParam("startArgs") startArgs: String,
        @RequestParam("clientMods") clientMods: String,
        @RequestParam("whiteListMods") whiteListMods: String,
        request: HttpServletRequest
    ): ResponseEntity<*> {
        // Deliberately NOT file.bytes.isEmpty(): size == 0L already answers that, and getBytes()
        // materialises the whole upload as a ByteArray -- with max-file-size at 5000MB that is an
        // OutOfMemoryError on every large upload, since a Java array cannot exceed about 2 GB.
        if (file.size == 0L ||
            minecraftVersion.isEmpty() ||
            modloader.isEmpty() ||
            modloaderVersion.isEmpty()
        ) {
            val zipResponse = ZipResponse(
                message = "Invalid ZIP-file, Minecraft version, Modloader or Modloader version configuration.",
                success = false,
                modPackId = null,
                runConfigId = null,
                serverPackId = null,
                status = ModPackStatus.ERROR
            )
            return ResponseEntity.badRequest().header(HttpHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON_VALUE)
                .body(zipResponse)
        }
        val form = UploadForm(minecraftVersion, modloader, modloaderVersion, startArgs, clientMods, whiteListMods)
        return uploadIntake.accept(file, form, request.remoteAddr)
    }

    /**
     * Where an upload stands: scanning, stored or refused, and once it has ended, the answer it came to. 404 for an id
     * this instance never took, or forgot an hour after the upload ended.
     */
    @GetMapping("/upload/{uploadId:[0-9a-f-]+}", produces = [MediaType.APPLICATION_JSON_VALUE])
    @ResponseBody
    fun uploadProgress(@PathVariable uploadId: String): ResponseEntity<UploadProgress> =
        uploadIntake.progress(uploadId)?.let { progress -> ResponseEntity.ok(progress) }
            ?: ResponseEntity.notFound().build()

    /**
     * Queue a server-pack generation for an already-uploaded modpack with a given run configuration. Refused with 503
     * while maintenance runs or the queue is full, and with 409 while the same modpack with the same run configuration
     * is queued or being generated. The generation limit's filter has already refused a request over its budget.
     */
    @PostMapping("/generate", produces = ["application/json"])
    @ResponseBody
    fun requestGeneration(
        @RequestParam("modPackID") modPackID: String,
        @RequestParam("minecraftVersion") minecraftVersion: String,
        @RequestParam("modloader") modloader: String,
        @RequestParam("modloaderVersion") modloaderVersion: String,
        @RequestParam("startArgs") startArgs: String,
        @RequestParam("clientMods") clientMods: String,
        @RequestParam("whiteListMods") whiteListMods: String
    ): ResponseEntity<ZipResponse> = maintenanceGate.runUnlessClosed {
        queueGeneration(modPackID, minecraftVersion, modloader, modloaderVersion, startArgs, clientMods, whiteListMods)
    } ?: MaintenanceRefusal.entity()

    private fun queueGeneration(
        modPackID: String,
        minecraftVersion: String,
        modloader: String,
        modloaderVersion: String,
        startArgs: String,
        clientMods: String,
        whiteListMods: String
    ): ResponseEntity<ZipResponse> {
        val modpack = modpackService.getModpack(modPackID)
        if (modpack.isEmpty) {
            return ResponseEntity.badRequest().header(HttpHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON_VALUE)
                .body(
                    ZipResponse(
                        message = "Modpack not found.",
                        success = false,
                        modPackId = modPackID,
                        runConfigId = null,
                        serverPackId = null,
                        status = ModPackStatus.ERROR
                    )
                )
        }
        val taskDetail = TaskDetail(modpack.get())
        taskDetail.modpack.status = ModPackStatus.QUEUED
        val runConfiguration = runConfigurationService.createRunConfig(
            minecraftVersion, modloader, modloaderVersion, startArgs, clientMods, whiteListMods
        )
        taskDetail.runConfiguration = runConfiguration
        val serverpack = modpack.get().serverPacks.lastOrNull { it.runConfiguration?.id == runConfiguration.id }
        if (serverpack != null) {
            return alreadyExists(modPackID, runConfiguration.id, serverpack.id)
        }
        // The check runs inside admit, on this thread, so the pack it finds is the one the answer names.
        var builtMeanwhile: ServerPack? = null
        val admission = taskExecutionServiceImpl.admit(taskDetail) { task ->
            builtPackOf(task).also { found -> builtMeanwhile = found } != null
        }
        return when (admission) {
            QueueAdmission.QUEUED -> ResponseEntity.ok().header(HttpHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON_VALUE)
                .body(
                    ZipResponse(
                        message = "Generation of ServerPack, from existing ModPack, with different config, queued.",
                        success = true,
                        modPackId = modPackID,
                        runConfigId = taskDetail.runConfiguration?.id,
                        serverPackId = null,
                        status = ModPackStatus.QUEUED
                    )
                )

            QueueAdmission.ALREADY_QUEUED -> ResponseEntity.status(HttpStatus.CONFLICT)
                .header(HttpHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON_VALUE)
                .body(
                    ZipResponse(
                        message = ALREADY_QUEUED_MESSAGE,
                        success = false,
                        modPackId = modPackID,
                        runConfigId = runConfiguration.id,
                        serverPackId = null,
                        status = ModPackStatus.QUEUED
                    )
                )

            QueueAdmission.PAUSED -> MaintenanceRefusal.entity()

            QueueAdmission.ALREADY_BUILT -> alreadyExists(modPackID, runConfiguration.id, builtMeanwhile?.id)

            QueueAdmission.FULL -> ResponseEntity.status(GenerationLimitRefusal.UNAVAILABLE_STATUS)
                .header(HttpHeaders.RETRY_AFTER, GenerationLimitRefusal.RETRY_AFTER_SECONDS.toString())
                .header(HttpHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON_VALUE)
                .body(GenerationLimitRefusal.queueFull())
        }
    }

    /** The answer for a build of [modPackID] with [runConfigId] that already left [serverPackId]. */
    private fun alreadyExists(modPackID: String, runConfigId: String?, serverPackId: String?): ResponseEntity<ZipResponse> =
        ResponseEntity.badRequest().header(HttpHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON_VALUE)
            .body(
                ZipResponse(
                    message = "Server Pack already exists for the requested ModPack and RunConfiguration.",
                    success = false,
                    modPackId = modPackID,
                    runConfigId = runConfigId,
                    serverPackId = serverPackId,
                    status = ModPackStatus.GENERATED
                )
            )

    /** The server pack [taskDetail]'s build left, read afresh rather than from the copy the request holds. */
    private fun builtPackOf(taskDetail: TaskDetail): ServerPack? {
        val modpackId = taskDetail.modpack.id ?: return null
        return modpackService.getModpack(modpackId).orElse(null)
            ?.serverPacks?.lastOrNull { it.runConfiguration?.id == taskDetail.runConfiguration?.id }
    }

    /** One page of the modpacks, newest first; [Paging] explains the parameters, the 400s and the headers. */
    @PagedList
    @GetMapping("/all", produces = ["application/json"])
    @ResponseBody
    fun getAllModPacks(
        @RequestParam(required = false) after: String?,
        @RequestParam(defaultValue = Paging.DEFAULT_SIZE_TEXT) size: Int,
        request: HttpServletRequest
    ): ResponseEntity<List<ModPack>> =
        Paging.answer(modpackService.getModpackPage(Paging.request(request, after, size, ModPackService.ORDER)), request)

    /** The pages of [getAllModPacks], under the name the paginated route always had. */
    @PagedList
    @GetMapping("/allpaginated", produces = ["application/json"])
    @ResponseBody
    fun getAllModPacksPaginated(
        @RequestParam(required = false) after: String?,
        @RequestParam(defaultValue = Paging.DEFAULT_SIZE_TEXT) size: Int,
        request: HttpServletRequest
    ): ResponseEntity<List<ModPack>> = getAllModPacks(after, size, request)

    /** One modpack by id. */
    @GetMapping("/{id:[0-9a-zA-Z]+}", produces = ["application/json"])
    @ResponseBody
    fun getModpack(@PathVariable id: String): ResponseEntity<ModPack> {
        val pack = modpackService.getModpack(id)
        return if (pack.isPresent) {
            ResponseEntity.ok().header(HttpHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON_VALUE).body(
                pack.get()
            )
        } else {
            ResponseEntity.notFound().header(HttpHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON_VALUE).build()
        }
    }

    /** The modpack a given server pack was generated from. */
    @GetMapping("byserverpack/{id:[0-9a-zA-Z]+}", produces = ["application/json"])
    @ResponseBody
    fun getModPackByServerPack(@PathVariable id: String): ResponseEntity<ModPack> {
        val pack = modpackService.getByServerPack(id)
        return if (pack.isPresent) {
            ResponseEntity.ok().header(HttpHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON_VALUE).body(
                pack.get()
            )
        } else {
            ResponseEntity.notFound().header(HttpHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON_VALUE).build()
        }
    }
}