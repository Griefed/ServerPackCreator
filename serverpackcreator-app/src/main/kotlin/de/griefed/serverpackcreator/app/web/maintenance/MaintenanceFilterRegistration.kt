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
package de.griefed.serverpackcreator.app.web.maintenance

import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * Registers [MaintenanceFilter] as a plain servlet filter for every request, ahead of the filters Spring adds.
 *
 * Every path, rather than the two it guards: the container matches filter patterns before Spring MVC normalises a
 * path, and the filter's own check costs one field read while the gate is open.
 */
@Configuration
class MaintenanceFilterRegistration {

    /** The registration, with the filter's order and a pattern that covers every request. */
    @Bean
    fun maintenanceFilter(gate: MaintenanceGate, objectMapper: ObjectMapper): FilterRegistrationBean<MaintenanceFilter> {
        val registration = FilterRegistrationBean(MaintenanceFilter(gate, objectMapper))
        registration.order = MaintenanceFilter.ORDER
        registration.urlPatterns = listOf("/*")
        return registration
    }
}
