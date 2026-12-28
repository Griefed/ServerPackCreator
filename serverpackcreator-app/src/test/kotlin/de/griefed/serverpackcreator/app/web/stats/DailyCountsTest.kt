/*
 * ServerPackCreator
 *
 * Copyright (c) 2023 Tim Hendriks
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package de.griefed.serverpackcreator.app.web.stats

import de.griefed.serverpackcreator.app.web.modpack.ModPack
import de.griefed.serverpackcreator.app.web.stats.creation.AmountPerDate
import io.mockk.every
import io.mockk.mockk
import org.bson.Document
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.data.mongodb.core.MongoOperations
import org.springframework.data.mongodb.core.aggregation.Aggregation
import org.springframework.data.mongodb.core.aggregation.AggregationResults
import org.springframework.data.mongodb.core.aggregation.TypedAggregation
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Pins the aggregation pipeline and the zone names [DailyCounts] relies on without a database; DailyCountsIT pins
 * what MongoDB counts.
 */
internal class DailyCountsTest {

    /** The pipeline is the one the route promises: dated documents only, grouped by their day, newest day first. */
    @Test
    fun theCountGroupsDatedDocumentsByTheirDayNewestFirst() {
        val stages = DailyCounts.pipeline(ModPack::class.java, "dateCreated", ZoneId.of("Europe/Berlin"))
            .toPipeline(Aggregation.DEFAULT_CONTEXT)

        assertEquals(
            listOf(
                Document("\$match", Document("dateCreated", Document("\$type", "date"))),
                Document(
                    "\$group",
                    Document(
                        "_id",
                        Document("\$dateToString", Document("format", "%Y-%m-%d")
                            .append("date", "\$dateCreated").append("timezone", "Europe/Berlin"))
                    ).append("creations", Document("\$sum", 1))
                ),
                Document("\$sort", Document("_id", -1))
            ),
            stages.toList()
        )
    }

    /**
     * A region keeps its Olson id; an offset — however Java spells it — reaches MongoDB as `+hh:mm`, never
     * `Z` or `+0:00`.
     */
    @Test
    fun aZoneIsNamedAsMongoDbReadsOne() {
        assertEquals("+00:00", DailyCounts.timezoneOf(ZoneOffset.UTC))
        assertEquals("+00:00", DailyCounts.timezoneOf(ZoneId.of("UTC")))
        assertEquals("+01:00", DailyCounts.timezoneOf(ZoneOffset.ofHours(1)))
        assertEquals("+05:30", DailyCounts.timezoneOf(ZoneId.of("GMT+05:30")))
        assertEquals("America/New_York", DailyCounts.timezoneOf(ZoneId.of("America/New_York")))
    }

    /** Each counted day comes back as an AmountPerDate, newest day first, in the order MongoDB grouped them. */
    @Test
    fun theDaysComeBackAsTheyWereCounted() {
        val operations: MongoOperations = mockk()
        val days = listOf(Document("_id", "2025-12-07").append("creations", 2),
            Document("_id", "2025-12-06").append("creations", 1))
        every { operations.aggregate(any<TypedAggregation<*>>(), Document::class.java) } returns
            AggregationResults(days, Document())

        assertEquals(
            listOf(AmountPerDate(2, "2025-12-07"), AmountPerDate(1, "2025-12-06")),
            DailyCounts.of(operations, ModPack::class.java, "dateCreated", ZoneOffset.UTC)
        )
    }
}
