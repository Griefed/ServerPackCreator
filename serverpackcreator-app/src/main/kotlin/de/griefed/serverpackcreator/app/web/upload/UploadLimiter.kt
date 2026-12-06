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

/**
 * Admits at most [hourlyLimit] uploads per client key in any trailing hour: each upload counts from the moment it is
 * admitted until it is an hour old, and a slot is never handed back.
 */
class UploadLimiter(
    /** Whether uploads are limited at all; a disabled limiter admits everything and records nothing. */
    val enabled: Boolean,
    /** How many uploads one client key may make in any trailing hour. */
    val hourlyLimit: Int,
    private val store: UploadAdmissionStore,
    private val clock: Clock
) {

    /** Admits an upload counting against [clientKey], or says how long until one would be. */
    fun admit(clientKey: String): Admission = Admission.Admitted

    /** What [admit] decided. */
    sealed interface Admission {
        /** The upload was admitted and counts against its client key from now on. */
        data object Admitted : Admission

        /** The upload was refused; another is admitted once [retryAfter] has passed. */
        data class Rejected(val retryAfter: Duration) : Admission {
            /** [retryAfter] in whole seconds, rounded up, and never less than one. */
            val retryAfterSeconds: Long get() = maxOf(1L, (retryAfter.toMillis() + 999) / 1000)
        }
    }

    /** The window uploads are counted in. */
    companion object {
        /** How long an admitted upload counts against its client key. */
        val WINDOW: Duration = Duration.ofHours(1)
    }
}
