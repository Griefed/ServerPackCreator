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
import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceGate
import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceRefusal
import de.griefed.serverpackcreator.app.web.scan.UploadScreening
import de.griefed.serverpackcreator.app.web.serverpack.runconfiguration.RunConfigurationService
import de.griefed.serverpackcreator.app.web.storage.StorageException
import de.griefed.serverpackcreator.app.web.task.TaskDetail
import de.griefed.serverpackcreator.app.web.task.TaskExecutionServiceImpl
import de.griefed.serverpackcreator.app.web.upload.ClientKey
import de.griefed.serverpackcreator.app.web.upload.UploadLimitFilter
import jakarta.servlet.http.HttpServletRequest
import org.apache.logging.log4j.kotlin.cachedLoggerOf
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.core.io.FileSystemResource
import org.springframework.core.io.Resource
import org.springframework.data.domain.PageRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.util.MimeTypeUtils
import org.springframework.web.bind.annotation.*
import org.springframework.web.multipart.MultipartFile

/**
 * The modpack half of the public v2 API: upload an archive, ask for a server pack to be generated from it,
 * and read back what exists. Delegates to `ModPackService`; the generation itself is queued, not done here.
 */
@RestController
@CrossOrigin(origins = ["*"])
@RequestMapping("/api/v2/modpacks")
@Suppress("unused")
class ModPackController @Autowired constructor(
    private val modpackService: ModPackService,
    private val runConfigurationService: RunConfigurationService,
    private val taskExecutionServiceImpl: TaskExecutionServiceImpl,
    private val maintenanceGate: MaintenanceGate,
    private val uploadScreening: UploadScreening
) {
    private val log by lazy { cachedLoggerOf(this.javaClass) }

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
     * Accept an uploaded archive. A hash-identical upload is recognised and answered with the existing modpack
     * rather than stored twice — the response says which case it was. A valid upload is screened by the virus scan
     * first, outside the maintenance gate because a scan can take minutes, under the client key the upload limit filter
     * left on the request. Refused with 503 while maintenance runs: the body has been read by the time this runs, so an
     * upload still arriving when maintenance began ends here.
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
    ): ResponseEntity<ZipResponse> {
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
        val clientKey = request.getAttribute(UploadLimitFilter.CLIENT_KEY_ATTRIBUTE) as? String
            ?: ClientKey.of(request.remoteAddr)
        uploadScreening.screen(file, clientKey)?.let { refusal -> return refusal }
        return maintenanceGate.runUnlessClosed {
            storeUpload(file, minecraftVersion, modloader, modloaderVersion, startArgs, clientMods, whiteListMods)
        } ?: MaintenanceRefusal.entity()
    }

    private fun storeUpload(
        file: MultipartFile,
        minecraftVersion: String,
        modloader: String,
        modloaderVersion: String,
        startArgs: String,
        clientMods: String,
        whiteListMods: String
    ): ResponseEntity<ZipResponse> {
        var zipResponse: ZipResponse
        val runConfig = runConfigurationService.createRunConfig(
            minecraftVersion, modloader, modloaderVersion, startArgs, clientMods, whiteListMods
        )
        try {
            val modpack = modpackService.saveUploadedFile(file)
            val taskDetail = TaskDetail(modpack)
            taskDetail.runConfiguration = runConfig
            taskExecutionServiceImpl.submitTaskInQueue(taskDetail)
            zipResponse = ZipResponse(
                message = "File is being stored and will be queued for checks.",
                success = true,
                modPackId = modpack.id,
                runConfigId = taskDetail.runConfiguration?.id,
                serverPackId = null,
                status = ModPackStatus.QUEUED
            )
            return ResponseEntity.ok().header(HttpHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON_VALUE)
                .body(zipResponse)
        } catch (ex: StorageException) {
            zipResponse = ZipResponse(
                message = ex.message!!,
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
            return ResponseEntity.badRequest().header(HttpHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON_VALUE)
                .body(zipResponse)
        }
    }

    /**
     * Queue a server-pack generation for an already-uploaded modpack with a given run configuration. Refused with 503
     * while maintenance runs.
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
            return ResponseEntity.badRequest().header(HttpHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON_VALUE)
                .body(
                    ZipResponse(
                        message = "Server Pack already exists for the requested ModPack and RunConfiguration.",
                        success = false,
                        modPackId = modPackID,
                        runConfigId = runConfiguration.id,
                        serverPackId = serverpack.id,
                        status = ModPackStatus.GENERATED
                    )
                )
        }
        taskExecutionServiceImpl.submitTaskInQueue(taskDetail)
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON_VALUE)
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
    }

    /** Every modpack, newest first. Unbounded — prefer the paginated route. */
    @GetMapping("/all", produces = ["application/json"])
    @ResponseBody
    fun getAllModPacks(): ResponseEntity<List<ModPack>> {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON_VALUE).body(
            modpackService.getModpacks()
        )
    }

    /** One page of modpacks, newest first. */
    @GetMapping("/allpaginated", produces = ["application/json"])
    @ResponseBody
    fun getAllModPacksPaginated(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "100") size: Int
    ): ResponseEntity<List<ModPack>> {
        val modpacks = mutableListOf<ModPack>()
        val sizedPage = PageRequest.of(page, size)
        val pageModpacks = modpackService.getModpacks(sizedPage)
        modpacks.addAll(pageModpacks.content)
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON_VALUE).body(
            modpacks
        )
    }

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