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
package de.griefed.serverpackcreator.app.web.upload

import com.mongodb.MongoTimeoutException
import org.springframework.dao.DataAccessResourceFailureException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Collections

/** A clock a test moves by hand. */
internal class MutableClock(var now: Instant) : Clock() {
    override fun instant(): Instant = now
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId?): Clock = this
}

/** Admissions held in memory. [readDelay] holds every read open for a while, which widens any check-then-record race. */
internal class InMemoryAdmissionStore(private val readDelay: Duration = Duration.ZERO) : UploadAdmissionStore {
    val records: MutableList<Pair<String, Instant>> = Collections.synchronizedList(mutableListOf())

    override fun admittedAfter(clientKey: String, since: Instant): List<Instant> {
        val found = synchronized(records) { records.filter { it.first == clientKey && it.second.isAfter(since) } }
        if (!readDelay.isZero) {
            Thread.sleep(readDelay.toMillis())
        }
        return found.map { it.second }
    }

    override fun record(clientKey: String, at: Instant) {
        records += clientKey to at
    }
}

/** A store whose database cannot be reached, failing the way Spring Data reports it. */
internal class UnreachableAdmissionStore : UploadAdmissionStore {
    private fun unreachable(): Nothing = throw DataAccessResourceFailureException(
        "Timed out", MongoTimeoutException("No server chosen within 30000 ms")
    )

    override fun admittedAfter(clientKey: String, since: Instant): List<Instant> = unreachable()

    override fun record(clientKey: String, at: Instant) = unreachable()
}

/** 2027-03-27 at [time], UTC; the day the scenarios in the brief play out on. */
internal fun on27th(time: String): Instant = Instant.parse("2027-03-27T${time}Z")
