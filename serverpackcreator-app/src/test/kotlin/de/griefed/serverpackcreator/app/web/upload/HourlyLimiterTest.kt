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

import de.griefed.serverpackcreator.app.web.upload.HourlyLimiter.Admission
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The sliding window [HourlyLimiter] enforces, driven by a clock the test moves, never by the database's TTL: at most
 * the limit in any trailing hour, each upload counting until it is exactly an hour old, and a slot never handed back.
 */
class HourlyLimiterTest {
    private val clock = MutableClock(on27th("11:55:00"))
    private val store = InMemoryAdmissionStore()
    private val client = "203.0.113.7"

    private fun limiter(enabled: Boolean = true, limit: Int = 5) = HourlyLimiter(enabled, limit, store, clock)

    private fun assertAdmitted(admission: Admission, moment: String) {
        assertEquals(Admission.Admitted, admission, "at $moment")
    }

    private fun assertRejected(admission: Admission, retryAfterSeconds: Long, moment: String) {
        val rejected = assertInstanceOf(Admission.Rejected::class.java, admission, "at $moment")
        assertEquals(retryAfterSeconds, rejected.retryAfterSeconds, "Retry-After at $moment")
    }

    private fun at(time: String) {
        clock.now = on27th(time)
    }

    @Test
    fun fiveUploadsAt1155ShutOutEveryAttemptUntilTheOldestIsAnHourOld() {
        val limiter = limiter()
        repeat(5) { assertAdmitted(limiter.admit(client), "11:55:00") }

        at("12:00:00")
        assertRejected(limiter.admit(client), 55 * 60, "12:00:00")
        at("12:54:59")
        assertRejected(limiter.admit(client), 1, "12:54:59")
        at("12:55:00")
        assertAdmitted(limiter.admit(client), "12:55:00, when the oldest is exactly an hour old")
    }

    @Test
    fun twoUploadsAt1155AndThreeAt1220FreeExactlyTwoSlotsAt1255() {
        val limiter = limiter()
        repeat(2) { assertAdmitted(limiter.admit(client), "11:55:00") }
        at("12:20:00")
        repeat(3) { assertAdmitted(limiter.admit(client), "12:20:00") }

        at("12:54:59")
        assertRejected(limiter.admit(client), 1, "12:54:59")
        at("12:55:00")
        repeat(2) { assertAdmitted(limiter.admit(client), "12:55:00") }
        assertRejected(limiter.admit(client), 25 * 60, "12:55:00, both freed slots taken")
        at("13:20:00")
        repeat(3) { assertAdmitted(limiter.admit(client), "13:20:00") }
        assertRejected(limiter.admit(client), 35 * 60, "13:20:00, all five taken again")
    }

    @Test
    fun aRefusedAttemptUsesUpNothing() {
        val limiter = limiter()
        repeat(5) { limiter.admit(client) }
        at("12:30:00")
        repeat(10) { assertRejected(limiter.admit(client), 25 * 60, "12:30:00") }

        assertEquals(5, store.records.size, "a refused attempt was recorded")
        at("12:55:00")
        assertAdmitted(limiter.admit(client), "12:55:00")
    }

    @Test
    fun eachClientKeyHasItsOwnAllowance() {
        val limiter = limiter(limit = 1)
        assertAdmitted(limiter.admit(client), "11:55:00")
        assertRejected(limiter.admit(client), 3600, "11:55:00")

        assertAdmitted(limiter.admit("2001:db8::/64"), "11:55:00, another key")
    }

    @Test
    fun aLoweredLimitWaitsUntilEnoughUploadsHaveAgedOut() {
        val generous = limiter(limit = 7)
        for (minute in listOf("00", "05", "10", "15", "20", "25", "30")) {
            at("12:$minute:00")
            assertAdmitted(generous.admit(client), "12:$minute:00")
        }

        at("12:40:00")
        // Seven count against a limit of five, so three have to age out: the third oldest goes at 13:10.
        assertRejected(limiter(limit = 5).admit(client), 30 * 60, "12:40:00")
    }

    @Test
    fun retryAfterIsRoundedUpToAWholeSecond() {
        val limiter = limiter(limit = 1)
        limiter.admit(client)

        clock.now = on27th("12:54:59").plusMillis(500)

        assertRejected(limiter.admit(client), 1, "12:54:59.500")
    }

    @Test
    fun admissionTimesAreKeptToTheMillisecondAsTheDatabaseKeepsThem() {
        val limiter = limiter(limit = 1)
        clock.now = on27th("11:55:00").plusNanos(999_999)
        assertAdmitted(limiter.admit(client), "11:55:00.000999999")
        assertEquals(on27th("11:55:00"), store.records.single().second)

        at("12:55:00")
        assertAdmitted(limiter.admit(client), "12:55:00, exactly an hour after the stored millisecond")
    }

    /** Vacuous against a limiter that admits everything and records nothing; it pins that disabling means exactly that. */
    @Test
    fun aDisabledLimiterNeverRejectsAndNeverWrites() {
        val limiter = limiter(enabled = false, limit = 1)

        repeat(20) { assertAdmitted(limiter.admit(client), "11:55:00") }

        assertEquals(emptyList<Pair<String, Instant>>(), store.records)
    }

    /** Vacuous against a limiter that reports the whole allowance; it pins what a fresh address is told. */
    @Test
    fun aFreshAddressHasItsWholeAllowanceAndNothingThatResets() {
        assertEquals(UploadAllowance(true, 5, 5, null, null), limiter().allowance(client))
    }

    @Test
    fun theAllowanceCountsWhatIsUsedAndSaysWhenTheOldestStopsCounting() {
        val limiter = limiter()
        repeat(2) { limiter.admit(client) }
        at("12:10:00")

        assertEquals(UploadAllowance(true, 5, 3, "2027-03-27T12:55:00Z", null), limiter.allowance(client))
    }

    @Test
    fun anExhaustedAllowanceSaysWhenTheNextUploadIsAdmitted() {
        val limiter = limiter()
        repeat(5) { limiter.admit(client) }
        at("12:00:00")

        assertEquals(UploadAllowance(true, 5, 0, "2027-03-27T12:55:00Z", 55 * 60), limiter.allowance(client))
    }

    @Test
    fun anExhaustedAllowanceUnderALoweredLimitWaitsForEnoughToAgeOut() {
        val generous = limiter(limit = 7)
        for (minute in listOf("00", "05", "10", "15", "20", "25", "30")) {
            at("12:$minute:00")
            generous.admit(client)
        }
        at("12:40:00")

        assertEquals(UploadAllowance(true, 5, 0, "2027-03-27T13:10:00Z", 30 * 60), limiter(limit = 5).allowance(client))
    }

    /** Vacuous against a limiter that never records; it pins that asking is free. */
    @Test
    fun askingForTheAllowanceUsesNoneOfIt() {
        val limiter = limiter(limit = 1)

        repeat(10) { limiter.allowance(client) }

        assertEquals(emptyList<Pair<String, Instant>>(), store.records)
        assertAdmitted(limiter.admit(client), "11:55:00, after asking ten times")
    }

    @Test
    fun aDisabledLimitHasNoAllowanceToReport() {
        assertEquals(UploadAllowance(false, null, null, null, null), limiter(enabled = false).allowance(client))
    }

    @Test
    fun concurrentUploadsFromOneAddressAdmitExactlyTheLimit() {
        val slowStore = InMemoryAdmissionStore(readDelay = Duration.ofMillis(20))
        val limiter = HourlyLimiter(true, 5, slowStore, clock)
        val threads = 32
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(threads)
        try {
            val decisions = (1..threads).map {
                pool.submit<Admission> {
                    start.await()
                    limiter.admit(client)
                }
            }
            start.countDown()

            val admitted = decisions.map { it.get(30, TimeUnit.SECONDS) }.count { it == Admission.Admitted }

            assertEquals(5, admitted, "admitted out of $threads concurrent uploads")
            assertEquals(5, slowStore.records.size, "recorded out of $threads concurrent uploads")
        } finally {
            pool.shutdownNow()
        }
    }
}
