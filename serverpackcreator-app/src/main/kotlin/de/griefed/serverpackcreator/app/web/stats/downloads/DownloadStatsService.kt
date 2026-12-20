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
package de.griefed.serverpackcreator.app.web.stats.downloads

import de.griefed.serverpackcreator.app.web.modpack.ModPack
import de.griefed.serverpackcreator.app.web.modpack.ModPackDownload
import de.griefed.serverpackcreator.app.web.modpack.ModPackDownloadRepository
import de.griefed.serverpackcreator.app.web.modpack.ModPackRepository
import de.griefed.serverpackcreator.app.web.serverpack.ServerPack
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackDownload
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackDownloadRepository
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackRepository
import de.griefed.serverpackcreator.app.web.stats.creation.AmountPerDate
import org.springframework.beans.factory.annotation.Autowired
import de.griefed.serverpackcreator.app.web.Paging
import de.griefed.serverpackcreator.app.web.Rows
import de.griefed.serverpackcreator.app.web.Scroll
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.MongoOperations
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.stereotype.Service
import java.text.DateFormat
import java.util.*

/**
 * Download statistics, read-only: the downloads counted per day over the whole series, and the recorded downloads one
 * page at a time in [HISTORY_ORDER], since the history grows by a row per download and only pages bound a read of it.
 */
@Service
class DownloadStatsService @Autowired constructor(
    private val modPackDownloadRepository: ModPackDownloadRepository,
    private val serverPackDownloadRepository: ServerPackDownloadRepository,
    private val modpackRepository: ModPackRepository,
    private val serverPackRepository: ServerPackRepository,
    private val mongoOperations: MongoOperations,
) {

    /** Modpack downloads aggregated per day, whole series, newest day first. */
    fun modPackDownloads(sort: Sort = Sort.by(Sort.Direction.DESC, "downloadedAt")): List<AmountPerDate> {
        val dates = mutableListOf<Date>()
        for (download in modPackDownloadRepository.findAll(sort)) {
            dates.add(download.downloadedAt)
        }
        return count(dates)
    }

    /** Server-pack downloads aggregated per day, whole series, newest day first. */
    fun serverPackDownloads(sort: Sort = Sort.by(Sort.Direction.DESC, "downloadedAt")): List<AmountPerDate> {
        val dates = mutableListOf<Date>()
        for (download in serverPackDownloadRepository.findAll(sort)) {
            dates.add(download.downloadedAt)
        }
        return count(dates)
    }

    /** [dates] counted per day, in the order the days first appear. */
    fun perDay(dates: List<Date>): List<AmountPerDate> = count(dates)

    private fun count(dates: List<Date>): List<AmountPerDate> {
        val creations = mutableListOf<AmountPerDate>()
        for (date in dates) {
            //skip if the date was already checked
            if (creations.any { it.date == dateToString(date) }) {
                continue
            }
            val dateStr = dateToString(date)
            val count = dates.count { stamp ->
                dateToString(stamp) == dateStr
            }
            creations.add(AmountPerDate(count, dateStr))
        }
        return creations
    }

    private fun dateToString(date: Date): String {
        return "${DateFormat.getInstance().format(date)}" //"${date.toLocaleString()}-${date.toLocalDate().monthValue}-${date.toLocalDate().dayOfMonth}"
    }

    /** One window of every recorded modpack download. */
    fun modPackDownloadHistory(scroll: Scroll): Rows<ModPackDownload> =
        Paging.read(mongoOperations, ModPackDownload::class.java, null, scroll)

    /** One window of every recorded server-pack download. */
    fun serverPackDownloadHistory(scroll: Scroll): Rows<ServerPackDownload> =
        Paging.read(mongoOperations, ServerPackDownload::class.java, null, scroll)

    /** One window of one modpack's recorded downloads, empty when no modpack has [modPackID]. */
    fun modPackDownloadHistory(modPackID: String, scroll: Scroll): Rows<ModPackDownload> =
        modpackRepository.findById(modPackID)
            .map { pack -> Paging.read(mongoOperations, ModPackDownload::class.java, Criteria.where("modPack").`is`(pack), scroll) }
            .orElseGet { Rows(emptyList(), 0, scroll, null) }

    /** One window of one server pack's recorded downloads, empty when no server pack has [serverPackID]. */
    fun serverPackDownloadHistory(serverPackID: String, scroll: Scroll): Rows<ServerPackDownload> =
        serverPackRepository.findById(serverPackID)
            .map { pack ->
                Paging.read(mongoOperations, ServerPackDownload::class.java, Criteria.where("serverPack").`is`(pack), scroll)
            }
            .orElseGet { Rows(emptyList(), 0, scroll, null) }

    /** The order recorded downloads are listed in. */
    companion object {
        /** Newest first, ties broken by id so that neighbouring pages neither overlap nor skip a row. */
        val HISTORY_ORDER: Sort = Sort.by(Sort.Direction.DESC, "downloadedAt").and(Sort.by(Sort.Direction.DESC, "id"))
    }
}