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
package de.griefed.serverpackcreator.app.web.stats

import de.griefed.serverpackcreator.app.web.PagedList
import de.griefed.serverpackcreator.app.web.Paging
import de.griefed.serverpackcreator.app.web.modpack.ModPackDownload
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackDownload
import de.griefed.serverpackcreator.app.web.stats.creation.AmountPerDate
import de.griefed.serverpackcreator.app.web.stats.creation.CreationStatsService
import de.griefed.serverpackcreator.app.web.stats.disk.DiskStatsData
import de.griefed.serverpackcreator.app.web.stats.disk.DiskStatsService
import de.griefed.serverpackcreator.app.web.stats.downloads.DownloadStatsService
import de.griefed.serverpackcreator.app.web.stats.packs.AmountStatsData
import de.griefed.serverpackcreator.app.web.stats.packs.AmountStatsService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseEntity
import org.springframework.util.MimeTypeUtils
import org.springframework.web.bind.annotation.*

/**
 * Read-only statistics for the SPA's dashboard: download counts, download history, creation times, disk usage
 * and the plain counts. Every route delegates to a service; nothing is computed here.
 */
@Suppress("unused")
@RestController
@CrossOrigin(origins = ["*"], exposedHeaders = [Paging.TOTAL_COUNT_HEADER, Paging.LINK_HEADER])
@RequestMapping("/api/v2/stats")
class StatsController @Autowired constructor(
    private val downloadStatsService: DownloadStatsService,
    private val diskStatsService: DiskStatsService,
    private val creationStatsService: CreationStatsService,
    private val amountStatsService: AmountStatsService
) {

    /** Modpack downloads per day, whole series. */
    @GetMapping("/downloads/modpacks")
    @ResponseBody
    fun modPackDownloads(): ResponseEntity<List<AmountPerDate>> {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON_VALUE).body(
            downloadStatsService.modPackDownloads()
        )
    }

    /**
     * Modpack downloads counted per day within one page of the history, with the history's total and links, so a caller
     * walks the history's pages. The total counts downloads, not days, and a day that straddles two pages appears on
     * both, each with its part of the count.
     */
    @PagedList
    @GetMapping("/downloads/modpackspaginated", produces = ["application/json"])
    @ResponseBody
    fun modPackDownloadsPaginated(
        @RequestParam(required = false) after: String?,
        @RequestParam(defaultValue = Paging.DEFAULT_SIZE_TEXT) size: Int,
        request: HttpServletRequest
    ): ResponseEntity<List<AmountPerDate>> {
        val downloads = downloadStatsService.modPackDownloadHistory(historyPage(request, after, size))
        return Paging.answer(downloads, downloadStatsService.perDay(downloads.content.map { it.downloadedAt }), request)
    }

    /** Server-pack downloads per day, whole series. */
    @GetMapping("/downloads/serverpacks")
    @ResponseBody
    fun serverPackDownloads(): ResponseEntity<List<AmountPerDate>> {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON_VALUE).body(
            downloadStatsService.serverPackDownloads()
        )
    }

    /** Server-pack downloads per day within one page of the history, like [modPackDownloadsPaginated]. */
    @PagedList
    @GetMapping("/downloads/serverpackspaginated", produces = ["application/json"])
    @ResponseBody
    fun serverPackDownloadsPaginated(
        @RequestParam(required = false) after: String?,
        @RequestParam(defaultValue = Paging.DEFAULT_SIZE_TEXT) size: Int,
        request: HttpServletRequest
    ): ResponseEntity<List<AmountPerDate>> {
        val downloads = downloadStatsService.serverPackDownloadHistory(historyPage(request, after, size))
        return Paging.answer(downloads, downloadStatsService.perDay(downloads.content.map { it.downloadedAt }), request)
    }

    /** One page of every recorded modpack download, newest first; [Paging] explains the parameters and the headers. */
    @PagedList
    @GetMapping("/downloads/modpacks/history")
    @ResponseBody
    fun modPackDownloadHistory(
        @RequestParam(required = false) after: String?,
        @RequestParam(defaultValue = Paging.DEFAULT_SIZE_TEXT) size: Int,
        request: HttpServletRequest
    ): ResponseEntity<List<ModPackDownload>> =
        Paging.answer(downloadStatsService.modPackDownloadHistory(historyPage(request, after, size)), request)

    /** The pages of [modPackDownloadHistory], under the name the paginated route always had. */
    @PagedList
    @GetMapping("/downloads/modpacks/historypaginated", produces = ["application/json"])
    @ResponseBody
    fun modPackDownloadHistoryPaginated(
        @RequestParam(required = false) after: String?,
        @RequestParam(defaultValue = Paging.DEFAULT_SIZE_TEXT) size: Int,
        request: HttpServletRequest
    ): ResponseEntity<List<ModPackDownload>> = modPackDownloadHistory(after, size, request)

    /** One page of every recorded server-pack download, newest first. */
    @PagedList
    @GetMapping("/downloads/serverpacks/history")
    @ResponseBody
    fun serverPackDownloadHistory(
        @RequestParam(required = false) after: String?,
        @RequestParam(defaultValue = Paging.DEFAULT_SIZE_TEXT) size: Int,
        request: HttpServletRequest
    ): ResponseEntity<List<ServerPackDownload>> =
        Paging.answer(downloadStatsService.serverPackDownloadHistory(historyPage(request, after, size)), request)

    /** The pages of [serverPackDownloadHistory], under the name the paginated route always had. */
    @PagedList
    @GetMapping("/downloads/serverpacks/historypaginated")
    @ResponseBody
    fun serverPackDownloadHistoryPaginated(
        @RequestParam(required = false) after: String?,
        @RequestParam(defaultValue = Paging.DEFAULT_SIZE_TEXT) size: Int,
        request: HttpServletRequest
    ): ResponseEntity<List<ServerPackDownload>> = serverPackDownloadHistory(after, size, request)

    /** One page of one modpack's recorded downloads. */
    @PagedList
    @GetMapping("/downloads/modpacks/{modPackID}")
    @ResponseBody
    fun allDownloadsForModPack(
        @PathVariable modPackID: String,
        @RequestParam(required = false) after: String?,
        @RequestParam(defaultValue = Paging.DEFAULT_SIZE_TEXT) size: Int,
        request: HttpServletRequest
    ): ResponseEntity<List<ModPackDownload>> =
        Paging.answer(downloadStatsService.modPackDownloadHistory(modPackID, historyPage(request, after, size)), request)

    /** One page of one server pack's recorded downloads. A separate route from the modpack one on purpose — the two paths must not collide. */
    @PagedList
    @GetMapping("/downloads/serverpacks/{serverPackID}")
    @ResponseBody
    fun allDownloadsForServerPack(
        @PathVariable serverPackID: String,
        @RequestParam(required = false) after: String?,
        @RequestParam(defaultValue = Paging.DEFAULT_SIZE_TEXT) size: Int,
        request: HttpServletRequest
    ): ResponseEntity<List<ServerPackDownload>> =
        Paging.answer(downloadStatsService.serverPackDownloadHistory(serverPackID, historyPage(request, after, size)), request)

    private fun historyPage(request: HttpServletRequest, after: String?, size: Int) =
        Paging.request(request, after, size, DownloadStatsService.HISTORY_ORDER)

    /** Free, total and SPC-occupied space per relevant directory. */
    @GetMapping("/disk")
    @ResponseBody
    fun diskStats(): ResponseEntity<List<DiskStatsData>> {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON_VALUE).body(
            diskStatsService.stats
        )
    }

    /** How many modpacks were created per day. */
    @GetMapping("/creation/modpacks")
    @ResponseBody
    fun modPacksCreationTimes(): ResponseEntity<List<AmountPerDate>> {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON_VALUE).body(
            creationStatsService.getModpackTimeStamps()
        )
    }

    /** How many server packs were created per day. */
    @GetMapping("/creation/serverpacks")
    @ResponseBody
    fun serverPacksCreationTimes(): ResponseEntity<List<AmountPerDate>> {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON_VALUE).body(
            creationStatsService.getServerPackTimeStamps()
        )
    }

    /** Plain counts — packs, configurations, and the distinct versions and loaders in use. */
    @GetMapping("/packs")
    @ResponseBody
    fun amountStats(): ResponseEntity<AmountStatsData> {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_TYPE, MimeTypeUtils.APPLICATION_JSON_VALUE).body(
            amountStatsService.stats
        )
    }
}