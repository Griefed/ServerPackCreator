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
package de.griefed.serverpackcreator.app.web.stats.creation

import java.time.LocalDate
import java.time.ZoneId
import java.util.Date

/**
 * One day's count in a statistics series. The date is a string rather than a `Date` because it labels a day, not an
 * instant: the ISO-8601 date of the day in the server's time zone, `2026-12-13`.
 */
data class AmountPerDate(
    /** How many things happened on [date]. */
    val creations: Int,
    /** The day, as its ISO-8601 date. */
    val date: String
) {
    companion object {
        /** [dates] counted per day of [zone], in one pass, in the order the days first appear. */
        fun perDay(dates: Iterable<Date>, zone: ZoneId = ZoneId.systemDefault()): List<AmountPerDate> =
            dates.groupingBy { date -> LocalDate.ofInstant(date.toInstant(), zone) }
                .eachCountTo(LinkedHashMap())
                .map { (day, count) -> AmountPerDate(count, day.toString()) }
    }
}
