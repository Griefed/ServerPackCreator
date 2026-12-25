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
package de.griefed.serverpackcreator.app.web.reset

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * [ResetTimer] reports when the next reset runs and the server's time. The expected instants are worked out by hand
 * for Europe/Berlin, where 2027's clocks go forward on 28 March and back on 31 October, so a timer that counted in UTC
 * or added 24 hours would be off by an hour on exactly those days.
 */
class ResetTimerTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private val midnight = "0 0 0 * * *"

    /** A timer whose clock reads [at] in Europe/Berlin, the zone the scheduler's clock would be in there. */
    private fun timer(at: String, enabled: Boolean = true, cron: String = midnight) =
        ResetTimer(enabled, cron, Clock.fixed(Instant.parse(at), berlin))

    @Test
    fun aDisabledResetHasNoNextReset() {
        assertNull(timer("2027-03-27T12:00:00Z", enabled = false).nextReset())
    }

    @Test
    fun springsNeverCronHasNoNextReset() {
        assertNull(timer("2027-03-27T12:00:00Z", cron = "-").nextReset())
    }

    @Test
    fun anUnusableCronOnADisabledResetIsNoNextResetRatherThanAnError() {
        assertNull(timer("2027-03-27T12:00:00Z", enabled = false, cron = "not a cron").nextReset())
    }

    @Test
    fun theNextMidnightIsInTheSchedulersZoneOnBothSidesOfSpringForward() {
        val before = timer("2027-03-27T12:00:00Z").nextReset()
        val after = timer("2027-03-28T12:00:00Z").nextReset()

        assertEquals(Instant.parse("2027-03-27T23:00:00Z"), before, "midnight of the 28th, still CET (+01:00)")
        assertEquals(Instant.parse("2027-03-28T22:00:00Z"), after, "midnight of the 29th, already CEST (+02:00)")
        assertEquals(Duration.ofHours(23), Duration.between(before, after), "the day the clocks go forward is 23 hours")
    }

    @Test
    fun theNextMidnightIsInTheSchedulersZoneOnBothSidesOfFallBack() {
        val before = timer("2027-10-30T12:00:00Z").nextReset()
        val after = timer("2027-10-31T12:00:00Z").nextReset()

        assertEquals(Instant.parse("2027-10-30T22:00:00Z"), before, "midnight of the 31st, still CEST (+02:00)")
        assertEquals(Instant.parse("2027-10-31T23:00:00Z"), after, "midnight of 1 November, back on CET (+01:00)")
        assertEquals(Duration.ofHours(25), Duration.between(before, after), "the day the clocks go back is 25 hours")
    }

    @Test
    fun theServerTimeIsTheClocksTime() {
        assertEquals(Instant.parse("2027-03-27T12:00:00Z"), timer("2027-03-27T12:00:00Z").serverTime())
    }
}
