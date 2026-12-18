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

import de.griefed.serverpackcreator.app.web.modpack.ModPack
import de.griefed.serverpackcreator.app.web.modpack.ModPackService
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackService
import de.griefed.serverpackcreator.app.web.stats.creation.AmountPerDate
import de.griefed.serverpackcreator.app.web.stats.creation.CreationStatsService
import de.griefed.serverpackcreator.app.web.stats.downloads.DownloadStatsService
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Date

/** The statistics count per day of a time zone, each day labelled with its ISO-8601 date. */
internal class PerDayTest {

    private fun at(instant: String): Date = Date.from(Instant.parse(instant))

    @Test
    fun twoMomentsOfOneDayCountAsOneDay() {
        assertEquals(
            listOf(AmountPerDate(2, "2025-12-06")),
            AmountPerDate.perDay(listOf(at("2025-12-06T12:00:00Z"), at("2025-12-06T12:05:00Z")), ZoneOffset.UTC)
        )
    }

    @Test
    fun daysAreCountedApartInTheOrderTheyFirstAppear() {
        assertEquals(
            listOf(AmountPerDate(2, "2025-12-07"), AmountPerDate(1, "2025-12-06")),
            AmountPerDate.perDay(
                listOf(at("2025-12-07T10:00:00Z"), at("2025-12-06T09:00:00Z"), at("2025-12-07T08:00:00Z")),
                ZoneOffset.UTC
            )
        )
    }

    /** Midnight falls between these two moments in one zone and not in the other, so the zone decides the days. */
    @Test
    fun aDayIsTheDayOfTheZone() {
        val aroundMidnight = listOf(at("2025-12-06T23:30:00Z"), at("2025-12-07T00:30:00Z"))

        assertEquals(
            listOf(AmountPerDate(1, "2025-12-06"), AmountPerDate(1, "2025-12-07")),
            AmountPerDate.perDay(aroundMidnight, ZoneOffset.UTC)
        )
        assertEquals(listOf(AmountPerDate(2, "2025-12-07")), AmountPerDate.perDay(aroundMidnight, ZoneOffset.ofHours(1)))
    }

    @Test
    fun noMomentsMakeNoDays() {
        assertEquals(emptyList<AmountPerDate>(), AmountPerDate.perDay(emptyList()))
    }

    /** Both services count in the server's own zone. Noon UTC and five past fall on one day in every zone there is. */
    @Test
    fun theDownloadAndCreationStatisticsCountPerDayOfTheServersZone() {
        val noon = at("2025-12-06T12:00:00Z")
        val fivePast = at("2025-12-06T12:05:00Z")
        val oneDayOfTwo = listOf(AmountPerDate(2, LocalDate.ofInstant(noon.toInstant(), ZoneId.systemDefault()).toString()))
        val modpackService = mockk<ModPackService>()
        every { modpackService.getModpacks(any()) } returns listOf(
            ModPack().apply { dateCreated = noon },
            ModPack().apply { dateCreated = fivePast }
        )

        assertEquals(oneDayOfTwo, DownloadStatsService(mockk(), mockk(), mockk(), mockk()).perDay(listOf(noon, fivePast)))
        assertEquals(oneDayOfTwo, CreationStatsService(mockk<ServerPackService>(), modpackService).getModpackTimeStamps())
    }
}
