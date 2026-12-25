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

import de.griefed.serverpackcreator.app.web.DownloadCount
import de.griefed.serverpackcreator.app.web.DownloadDisposition
import de.griefed.serverpackcreator.app.web.PagedList
import de.griefed.serverpackcreator.app.web.Paging
import de.griefed.serverpackcreator.app.web.modpack.ModPackService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.core.io.FileSystemResource
import org.springframework.core.io.Resource
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.util.MimeTypeUtils
import org.springframework.web.bind.annotation.*

/**
 * RestController for everything server pack related, like downloads.<br></br> All requests are in
 * `/api/v2/serverpacks`.
 *
 * @author Griefed
 */
@Suppress("unused")
@RestController
@CrossOrigin(origins = ["*"], exposedHeaders = [Paging.TOTAL_COUNT_HEADER, Paging.LINK_HEADER])
@RequestMapping("/api/v2/serverpacks")
class ServerPackController @Autowired constructor(
    private val serverPackService: ServerPackService,
    private val modpackService: ModPackService
) {

    /**
     * Download a server pack by its ID, counting the download when the request starts one ([DownloadCount]).
     *
     * @author Griefed
     */
    @GetMapping(value = ["/download/{id:[0-9a-zA-Z]+}"], produces = ["application/zip"])
    @ResponseBody
    fun downloadServerPack(
        @PathVariable id: String,
        @RequestHeader(HttpHeaders.RANGE, required = false) range: String? = null,
        method: HttpMethod = HttpMethod.GET
    ): ResponseEntity<Resource> {
        val serverPack = serverPackService.getServerPack(id)
        return if (serverPack.isPresent) {
            val archive = serverPackService.getServerPackArchive(serverPack.get())
            if (archive.isEmpty) {
                ResponseEntity.notFound().build()
            } else {
                if (DownloadCount.isNewDownload(method, range, archive.get().length())) {
                    serverPackService.updateDownloadStats(id)
                }
                ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType("application/zip"))
                    // Built rather than interpolated -- see ModPackController.downloadModpack. The name here
                    // is generated rather than user-supplied, but the two headers should not differ in how
                    // carefully they are built.
                    .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        DownloadDisposition.attachment(downloadName(serverPack.get()))
                    )
                    .contentLength(archive.get().length())
                    .body(FileSystemResource(archive.get()))
            }
        } else {
            ResponseEntity.notFound().build()
        }
    }

    /**
     * What the browser is told to save the archive as.
     *
     * `ServerPack.fileName` already carries the `_server_pack.zip` suffix `zipBuilder` gave the archive,
     * so it is used as it is, with no suffix appended. A row that never got
     * a name falls back to its id, because the header is what the browser writes to disk and
     * `"null_server_pack.zip"` is a real filename a user would end up with.
     */
    private fun downloadName(serverPack: ServerPack): String =
        serverPack.fileName?.takeIf { it.isNotBlank() } ?: "${serverPack.id}_server_pack.zip"

    /**
     * Download a server pack by the modpack and run-configuration ID.
     *
     * [modPackId] — The id of the modpack from which the server pack was generated. [runConfigurationId] — The ID
     * of the run-configuration with which the server pack was generated. Returns gives the requester the requested
     * file as a download, if it was found.
     *
     * @author Griefed
     */
    @GetMapping(value = ["/download/{modPackId:[0-9]+}&{runConfigurationId:[0-9]+}"], produces = ["application/zip"])
    @ResponseBody
    fun downloadServerPack(
        @PathVariable modPackId: String,
        @PathVariable runConfigurationId: String,
        @RequestHeader(HttpHeaders.RANGE, required = false) range: String? = null,
        method: HttpMethod = HttpMethod.GET
    ): ResponseEntity<Resource> {
        val modpack = modpackService.getModpack(modPackId)
        if (modpack.isEmpty) {
            return ResponseEntity.notFound().build()
        }
        val serverPackId = modpack.get().serverPacks
            .lastOrNull { it.runConfiguration?.id == runConfigurationId }
            ?.id
            ?: return ResponseEntity.notFound().build()
        return downloadServerPack(serverPackId, range, method)
    }

    /** One page of the server packs, newest first; [Paging] explains the parameters, the 400s and the headers. */
    @PagedList
    @GetMapping("/all", produces = ["application/json"])
    @ResponseBody
    fun getAllServerPacks(
        @RequestParam(required = false) after: String?,
        @RequestParam(defaultValue = Paging.DEFAULT_SIZE_TEXT) size: Int,
        request: HttpServletRequest
    ): ResponseEntity<List<ServerPack>> =
        Paging.answer(serverPackService.getServerPackPage(Paging.request(request, after, size, ServerPackService.ORDER)), request)

    /** The pages of [getAllServerPacks], under the name the paginated route always had. */
    @PagedList
    @GetMapping("/allpaginated", produces = ["application/json"])
    @ResponseBody
    fun getAllServerPacksPaginated(
        @RequestParam(required = false) after: String?,
        @RequestParam(defaultValue = Paging.DEFAULT_SIZE_TEXT) size: Int,
        request: HttpServletRequest
    ): ResponseEntity<List<ServerPack>> = getAllServerPacks(after, size, request)

    /** One server pack by id. */
    @GetMapping("/{id:[0-9a-zA-Z]+}", produces = ["application/json"])
    @ResponseBody
    fun getServerPack(@PathVariable id: String): ResponseEntity<ServerPack> {
        return if (serverPackService.getServerPack(id).isPresent) {
            ResponseEntity.ok().header(HttpHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON_VALUE).body(
                serverPackService.getServerPack(id).get()
            )
        } else {
            ResponseEntity.notFound().build()
        }
    }

    /**
     * POST request for voting whether a server pack works or not. A POST because it changes the count, so a link
     * preview, a prefetch or an `<img>` on another page cannot cast one. It does not stop a forged vote: the controller
     * allows every origin and the route asks for no token, so a form on any page can still post one.
     *
     * [id] — The id of the server pack to vote for. [vote] — `up` or `down`, as in `/vote/42&up`. Returns
     * responseEntity OK/BadRequest/NotFound.
     *
     * @author Griefed
     */
    @PostMapping("/vote/{id:[0-9a-zA-Z]+}&{vote}")
    @ResponseBody
    fun voteForServerPack(@PathVariable("id") id: String, @PathVariable("vote") vote: String): ResponseEntity<Any> {
        return serverPackService.voteForServerPack(id, vote)
    }
}