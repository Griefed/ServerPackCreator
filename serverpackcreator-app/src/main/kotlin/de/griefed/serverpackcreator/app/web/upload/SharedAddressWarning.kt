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

import org.apache.logging.log4j.kotlin.KotlinLogger
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Warns, once, that a per-address limit counts a loopback or private peer while forwarded-header handling is off: behind
 * a reverse proxy every user arrives from the proxy's address, so all of them would share one limit.
 */
class SharedAddressWarning(
    /** What is limited, as the warning's first word names it, such as "Uploads". */
    private val limited: String,
    private val forwardedHeadersHandled: Boolean,
    /** The limit's own logger, so the warning reads as coming from the limit it concerns. */
    private val log: KotlinLogger
) {
    private val reported = AtomicBoolean(false)

    /** Warns about [remoteAddress] unless it is public, forwarded headers are handled, or the warning was given. */
    fun check(remoteAddress: String) {
        if (!forwardedHeadersHandled && ClientKey.isLocal(remoteAddress) && reported.compareAndSet(false, true)) {
            log.warn(
                "$limited are limited per client address, and $remoteAddress is a loopback or private address while " +
                        "forwarded-header handling is off. If ServerPackCreator runs behind a reverse proxy, all users " +
                        "may share one limit: set ${ForwardedHeaderHandling.STRATEGY_KEY} and make sure the container " +
                        "trusts the proxy. This warning is shown once."
            )
        }
    }
}
