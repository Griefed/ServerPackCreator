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

import de.griefed.serverpackcreator.app.web.stats.creation.AmountPerDate
import org.bson.Document
import org.springframework.data.mongodb.core.MongoOperations
import org.springframework.data.mongodb.core.aggregation.Aggregation
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Counts a collection's documents per day of a time zone inside MongoDB, newest day first, as [AmountPerDate.perDay] counts
 * them over the same documents read newest first, so a statistic never loads its collection.
 */
object DailyCounts {

    /**
     * [type]'s documents counted per day of [zone] by their date field [dateField]; a document without a date is
     * not counted.
     */
    fun of(
        operations: MongoOperations,
        type: Class<*>,
        dateField: String,
        zone: ZoneId = ZoneId.systemDefault()
    ): List<AmountPerDate> = operations.aggregate(pipeline(type, dateField, zone), Document::class.java).mappedResults
        .map { day -> AmountPerDate(day.getInteger("creations"), day.getString("_id")) }

    /** The aggregation [of] runs: dated documents only, grouped by their ISO date in [zone], newest day first. */
    internal fun pipeline(type: Class<*>, dateField: String, zone: ZoneId) = Aggregation.newAggregation(
        type,
        Aggregation.stage(Document("\$match", Document(dateField, Document("\$type", "date")))),
        Aggregation.stage(
            Document(
                "\$group",
                Document(
                    "_id",
                    Document(
                        "\$dateToString",
                        Document("format", "%Y-%m-%d").append("date", "\$$dateField").append("timezone", timezoneOf(zone))
                    )
                ).append("creations", Document("\$sum", 1))
            )
        ),
        Aggregation.stage(Document("\$sort", Document("_id", -1)))
    )

    /**
     * [zone] as MongoDB's `timezone` names one: a region by its Olson id, a fixed offset as `+hh:mm`, since MongoDB
     * reads neither Java's `Z` nor a region that is only an offset.
     */
    internal fun timezoneOf(zone: ZoneId): String = when (val normalized = zone.normalized()) {
        ZoneOffset.UTC -> "+00:00"
        else -> normalized.id
    }
}
