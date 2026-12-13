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

import com.fasterxml.jackson.databind.ObjectMapper
import de.griefed.serverpackcreator.api.settings.WebserviceConfig
import de.griefed.serverpackcreator.app.web.webserviceConfigOf
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment
import java.time.Clock

/**
 * Builds the [UploadLimiter], the [AddressLists] and the [UploadBans] from the webservice's settings and registers
 * [UploadLimitFilter] as a plain servlet filter for every request, right behind the maintenance filter.
 */
@Configuration
class UploadLimitConfiguration {

    /** The limiter, with the settings Spring resolved for it. */
    @Bean
    fun uploadLimiter(environment: Environment, store: UploadAdmissionStore): UploadLimiter {
        val settings = webserviceConfigOf(
            environment, WebserviceConfig.UPLOAD_LIMIT_ENABLED_KEY, WebserviceConfig.UPLOAD_LIMIT_HOURLY_KEY
        )
        return UploadLimiter(settings.uploadLimitEnabled, settings.uploadLimitHourly, store, Clock.systemUTC())
    }

    /** The whitelist and the blacklist, as the webservice's settings spell them. */
    @Bean
    fun addressLists(environment: Environment): AddressLists {
        val settings = webserviceConfigOf(
            environment, WebserviceConfig.IP_WHITELIST_KEY, WebserviceConfig.IP_BLACKLIST_KEY
        )
        return AddressLists.of(settings.ipWhitelist, settings.ipBlacklist)
    }

    /** The bans, switched by the webservice's settings, sparing the whitelist and barring the blacklist. */
    @Bean
    fun uploadBans(environment: Environment, store: UploadBanStore, addresses: AddressLists): UploadBans {
        val settings = webserviceConfigOf(environment, WebserviceConfig.BAN_UPLOADER_KEY)
        return UploadBans(settings.banUploaderIp, store, Clock.systemUTC(), addresses)
    }

    /**
     * The registration, with the filter's order and a pattern that covers every request. Refused under the `framework`
     * forwarded-header strategy, which would let each client choose the address the filter judges.
     */
    @Bean
    fun uploadLimitFilter(
        limiter: UploadLimiter,
        bans: UploadBans,
        environment: Environment,
        objectMapper: ObjectMapper
    ): FilterRegistrationBean<UploadLimitFilter> {
        ForwardedHeaderHandling.refuseFramework(environment)
        val filter = UploadLimitFilter(limiter, bans, ForwardedHeaderHandling.isOn(environment), objectMapper)
        val registration = FilterRegistrationBean(filter)
        registration.order = UploadLimitFilter.ORDER
        registration.urlPatterns = listOf("/*")
        return registration
    }
}
