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

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Admits at most [hourlyLimit] uploads per client key in any trailing hour: each upload counts from the moment it is
 * admitted until it is an hour old, and a slot is never handed back.
 *
 * Checking the count and recording the admission happen under one lock per key, so two uploads cannot both take the
 * last slot. The lock is in-process, which is enough for the single instance ServerPackCreator runs as; a second
 * instance sharing the database would need the check made atomic in the database instead.
 */
class UploadLimiter(
    /** Whether uploads are limited at all; a disabled limiter admits everything and records nothing. */
    val enabled: Boolean,
    /** How many uploads one client key may make in any trailing hour. */
    val hourlyLimit: Int,
    private val store: UploadAdmissionStore,
    private val clock: Clock
) {

    /** A fixed set of locks, picked by the key's hash, so memory stays bounded however many addresses upload. */
    private val locks = Array(LOCK_STRIPES) { ReentrantLock() }

    /** Admits an upload counting against [clientKey], or says how long until one would be. */
    fun admit(clientKey: String): Admission {
        if (!enabled) {
            return Admission.Admitted
        }
        return locks[Math.floorMod(clientKey.hashCode(), LOCK_STRIPES)].withLock {
            val now = now()
            val counted = counted(clientKey, now)
            if (counted.size >= hourlyLimit) {
                Admission.Rejected(Duration.between(now, nextRelease(counted)))
            } else {
                store.record(clientKey, now)
                Admission.Admitted
            }
        }
    }

    /** [clientKey]'s allowance right now, without using any of it. */
    fun allowance(clientKey: String): UploadAllowance {
        if (!enabled) {
            return UploadAllowance(false, null, null, null, null)
        }
        val now = now()
        val counted = counted(clientKey, now)
        val remaining = maxOf(0, hourlyLimit - counted.size)
        val release = if (counted.isEmpty()) null else nextRelease(counted)
        val retryAfterSeconds = if (remaining == 0 && release != null) {
            wholeSecondsRoundedUp(Duration.between(now, release))
        } else {
            null
        }
        return UploadAllowance(true, hourlyLimit, remaining, release?.toString(), retryAfterSeconds)
    }

    /** The current instant to the millisecond, the precision MongoDB keeps, so an admission compares as it reads back. */
    private fun now(): Instant = clock.instant().truncatedTo(ChronoUnit.MILLIS)

    /** When each of [clientKey]'s uploads that still count at [now] was admitted, oldest first. */
    private fun counted(clientKey: String, now: Instant): List<Instant> =
        store.admittedAfter(clientKey, now.minus(WINDOW)).sorted()

    /**
     * When one more upload becomes possible: while fewer than the limit count, when the oldest stops counting; otherwise
     * when enough have stopped to drop below the limit.
     */
    private fun nextRelease(counted: List<Instant>): Instant =
        counted[maxOf(0, counted.size - hourlyLimit)].plus(WINDOW)

    /** What [admit] decided. */
    sealed interface Admission {
        /** The upload was admitted and counts against its client key from now on. */
        data object Admitted : Admission

        /** The upload was refused; another is admitted once [retryAfter] has passed. */
        data class Rejected(val retryAfter: Duration) : Admission {
            /** [retryAfter] in whole seconds, rounded up, and never less than one. */
            val retryAfterSeconds: Long get() = wholeSecondsRoundedUp(retryAfter)
        }
    }

    /** The window uploads are counted in, and how the locks are spread. */
    companion object {
        /** How long an admitted upload counts against its client key. */
        val WINDOW: Duration = Duration.ofHours(1)

        private const val LOCK_STRIPES = 64

        /** [duration] in whole seconds, rounded up so a client never retries early, and never less than one. */
        private fun wholeSecondsRoundedUp(duration: Duration): Long = maxOf(1L, (duration.toMillis() + 999) / 1000)
    }
}
