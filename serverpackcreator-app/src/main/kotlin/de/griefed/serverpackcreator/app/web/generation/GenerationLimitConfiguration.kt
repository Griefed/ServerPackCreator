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
package de.griefed.serverpackcreator.app.web.generation

import com.fasterxml.jackson.databind.ObjectMapper
import de.griefed.serverpackcreator.api.settings.WebserviceConfig
import de.griefed.serverpackcreator.app.web.task.GenerationQueueCapacity
import de.griefed.serverpackcreator.app.web.task.QueueOccupancy
import de.griefed.serverpackcreator.app.web.upload.ForwardedHeaderHandling
import de.griefed.serverpackcreator.app.web.upload.HourlyLimiter
import de.griefed.serverpackcreator.app.web.webserviceConfigOf
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment
import org.springframework.data.mongodb.core.MongoTemplate
import java.time.Clock

/**
 * Builds the generation queue's capacity and the generation limit from the webservice's settings, and registers
 * [GenerationLimitFilter] as a plain servlet filter for every request, right behind the upload limit's.
 */
@Configuration
class GenerationLimitConfiguration {

    /** How many builds the generation queue holds, queued or running. */
    @Bean
    fun generationQueueCapacity(environment: Environment): GenerationQueueCapacity =
        GenerationQueueCapacity(
            webserviceConfigOf(environment, WebserviceConfig.GENERATION_QUEUE_CAPACITY_KEY).generationQueueCapacity
        )

    /**
     * The registration, with the filter's order and a pattern that covers every request. Its limiter counts in a store
     * of its own, and is no bean, so the upload limit's limiter stays the only one to inject. Refused under the
     * `framework` forwarded-header strategy, which would let each client choose the address the filter judges.
     */
    @Bean
    fun generationLimitFilter(
        environment: Environment,
        mongoTemplate: MongoTemplate,
        queue: QueueOccupancy,
        objectMapper: ObjectMapper
    ): FilterRegistrationBean<GenerationLimitFilter> {
        ForwardedHeaderHandling.refuseFramework(environment)
        val settings = webserviceConfigOf(
            environment, WebserviceConfig.GENERATION_LIMIT_ENABLED_KEY, WebserviceConfig.GENERATION_LIMIT_HOURLY_KEY
        )
        val limiter = HourlyLimiter(
            settings.generationLimitEnabled,
            settings.generationLimitHourly,
            MongoGenerationAdmissionStore(mongoTemplate),
            Clock.systemUTC()
        )
        val filter = GenerationLimitFilter(limiter, queue, ForwardedHeaderHandling.isOn(environment), objectMapper)
        val registration = FilterRegistrationBean(filter)
        registration.order = GenerationLimitFilter.ORDER
        registration.urlPatterns = listOf("/*")
        return registration
    }
}
