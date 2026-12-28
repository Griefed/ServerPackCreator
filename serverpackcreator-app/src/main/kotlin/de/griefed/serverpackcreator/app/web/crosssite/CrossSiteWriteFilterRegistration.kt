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
package de.griefed.serverpackcreator.app.web.crosssite

import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * Registers [CrossSiteWriteFilter] as a plain servlet filter for every request, ahead of the maintenance filter. Every
 * path, for the reason the maintenance filter's registration gives: the container matches patterns before Spring MVC
 * normalises a path, and the check costs a method comparison for every request but a `POST`.
 */
@Configuration
class CrossSiteWriteFilterRegistration {

    /** The registration, with the filter's order and a pattern that covers every request. */
    @Bean
    fun crossSiteWriteFilter(objectMapper: ObjectMapper): FilterRegistrationBean<CrossSiteWriteFilter> {
        val registration = FilterRegistrationBean(CrossSiteWriteFilter(objectMapper))
        registration.order = CrossSiteWriteFilter.ORDER
        registration.urlPatterns = listOf("/*")
        return registration
    }
}
