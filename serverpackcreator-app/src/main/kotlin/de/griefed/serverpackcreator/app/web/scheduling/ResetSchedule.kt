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
package de.griefed.serverpackcreator.app.web.scheduling

import de.griefed.serverpackcreator.api.settings.WebserviceConfig
import de.griefed.serverpackcreator.app.web.reset.ResetService
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.scheduling.support.CronExpression
import org.springframework.stereotype.Service

/**
 * Triggers the webservice's reset on its cron. Exists only while the reset is enabled, so a disabled reset is neither
 * scheduled nor validated; the logic lives in [ResetService].
 *
 * An enabled reset with an unusable cron stops the application at startup, naming the property: Spring's own refusal
 * names only the method. Spring's `-` is accepted and means never, as it does for the other schedules.
 */
@Suppress("unused")
@Service
@ConditionalOnProperty(name = [WebserviceConfig.RESET_ENABLED_KEY], havingValue = "true")
class ResetSchedule @Autowired constructor(
    private val resetService: ResetService,
    @Value($$"${de.griefed.serverpackcreator.spring.schedules.reset}") cron: String
) {

    init {
        check(cron == Scheduled.CRON_DISABLED || CronExpression.isValidExpression(cron)) {
            "${WebserviceConfig.RESET_SCHEDULE_KEY} is not a valid cron expression: '$cron'. Use six fields " +
                    "(second minute hour day-of-month month day-of-week), or '-' to never run the reset."
        }
    }

    @Scheduled(cron = $$"${de.griefed.serverpackcreator.spring.schedules.reset}")
    private fun reset() {
        resetService.reset()
    }
}
