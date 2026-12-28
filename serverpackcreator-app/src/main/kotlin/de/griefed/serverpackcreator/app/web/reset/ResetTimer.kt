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

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.scheduling.support.CronExpression
import org.springframework.scheduling.support.CronTrigger
import org.springframework.scheduling.support.SimpleTriggerContext
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Instant

/**
 * When the next reset runs, for the web UI's countdown, and the server's own time to count against.
 *
 * Computed the way the scheduler computes its own next run: `@Scheduled` builds a zone-less [CronTrigger] from the same
 * property, which takes its zone from the clock it is asked with, and the scheduler's clock is the system clock in the
 * JVM's default zone. Anything else, a fixed 24 hours or UTC arithmetic, disagrees with the actual reset by an hour on
 * the days the clocks change.
 */
@Component
class ResetTimer(
    private val enabled: Boolean,
    private val cron: String,
    private val clock: Clock
) {

    /** The constructor Spring uses: the scheduler's default clock, over the properties the scheduler reads. */
    @Autowired
    constructor(
        @Value($$"${de.griefed.serverpackcreator.spring.reset.enabled:false}") enabled: String,
        @Value($$"${de.griefed.serverpackcreator.spring.schedules.reset:-}") cron: String
    ) : this(enabled.equals("true", ignoreCase = true), cron, Clock.systemDefaultZone())

    /** Whether the reset is enabled at all. */
    val resetEnabled: Boolean get() = enabled

    /** When the next reset runs; `null` while it is disabled or set never to run. */
    fun nextReset(): Instant? {
        if (!enabled || cron == Scheduled.CRON_DISABLED || !CronExpression.isValidExpression(cron)) {
            return null
        }
        return CronTrigger(cron).nextExecution(SimpleTriggerContext(clock))
    }

    /** The server's time, so a client with a wrong clock can still count down correctly. */
    fun serverTime(): Instant = clock.instant()
}
