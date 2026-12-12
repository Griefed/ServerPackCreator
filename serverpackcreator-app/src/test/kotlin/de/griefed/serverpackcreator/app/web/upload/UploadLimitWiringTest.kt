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
import de.griefed.serverpackcreator.app.web.WebService
import de.griefed.serverpackcreator.app.web.scan.InMemoryBanStore
import de.griefed.serverpackcreator.app.web.shippedProperties
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.boot.Banner
import org.springframework.boot.WebApplicationType
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import java.io.File
import java.nio.file.Path
import kotlin.io.path.writeText

/**
 * How the [UploadLimiter] and the address lists behind [UploadBans] get their settings, asked of a real Spring application
 * over the property files the webservice reads: the shipped default limits every address to five uploads an hour and
 * lists no address, and a user's override reaches both.
 */
class UploadLimitWiringTest {

    @TempDir
    lateinit var tempDir: Path

    /** The limiter, its filter and nothing else of the application. */
    @Configuration
    @Import(UploadLimitConfiguration::class)
    class LimitOnly {
        @Bean
        fun uploadAdmissionStore(): UploadAdmissionStore = InMemoryAdmissionStore()

        @Bean
        fun uploadBanStore(): UploadBanStore = InMemoryBanStore()

        @Bean
        fun objectMapper(): ObjectMapper = ObjectMapper()
    }

    private fun start(vararg args: String): ConfigurableApplicationContext =
        SpringApplicationBuilder(LimitOnly::class.java)
            .web(WebApplicationType.NONE)
            .bannerMode(Banner.Mode.OFF)
            .logStartupInfo(false)
            .run(*args)

    private fun locations(userHome: File) = WebService.configLocationArgument(
        shippedProperties(tempDir), tempDir.resolve("overrides.properties").toFile(), userHome
    )

    @Test
    fun theShippedDefaultLimitsEveryAddressToFiveUploadsAnHour() {
        val userHome = tempDir.resolve("user-home").toFile().apply { mkdirs() }

        start(locations(userHome)).use { context ->
            assertEquals("true", context.environment.getProperty(WebserviceConfig.UPLOAD_LIMIT_ENABLED_KEY))
            assertEquals("5", context.environment.getProperty(WebserviceConfig.UPLOAD_LIMIT_HOURLY_KEY))
            val limiter = context.getBean(UploadLimiter::class.java)
            assertTrue(limiter.enabled, "the shipped default left uploads unlimited")
            assertEquals(5, limiter.hourlyLimit)
        }
    }

    @Test
    fun aUsersOverrideReachesTheLimiter() {
        val userHome = tempDir.resolve("user-home").toFile().apply { mkdirs() }
        File(userHome, "serverpackcreator.properties").toPath().writeText(
            "${WebserviceConfig.UPLOAD_LIMIT_ENABLED_KEY}=false\n${WebserviceConfig.UPLOAD_LIMIT_HOURLY_KEY}=12\n"
        )

        start(locations(userHome)).use { context ->
            val limiter = context.getBean(UploadLimiter::class.java)
            assertFalse(limiter.enabled, "the override did not switch the limit off")
            assertEquals(12, limiter.hourlyLimit)
        }
    }

    @Test
    fun anInvalidLimitFallsBackToFive() {
        start("--${WebserviceConfig.UPLOAD_LIMIT_HOURLY_KEY}=0", "--${WebserviceConfig.UPLOAD_LIMIT_ENABLED_KEY}=ture").use { context ->
            val limiter = context.getBean(UploadLimiter::class.java)
            assertTrue(limiter.enabled, "a typo switched the limit off")
            assertEquals(5, limiter.hourlyLimit)
        }
    }

    @Test
    fun theShippedDefaultListsNoAddress() {
        val userHome = tempDir.resolve("user-home").toFile().apply { mkdirs() }

        start(locations(userHome)).use { context ->
            assertEquals("", context.environment.getProperty(WebserviceConfig.IP_WHITELIST_KEY))
            assertEquals("", context.environment.getProperty(WebserviceConfig.IP_BLACKLIST_KEY))
            val bans = context.getBean(UploadBans::class.java)
            assertFalse(bans.whitelisted("10.8.3.4"))
            assertFalse(bans.blacklisted("80.234.1.2"))
        }
    }

    @Test
    fun theListsAUserConfiguresReachTheBans() {
        val userHome = tempDir.resolve("user-home").toFile().apply { mkdirs() }
        File(userHome, "serverpackcreator.properties").toPath().writeText(
            "${WebserviceConfig.IP_WHITELIST_KEY}=172.9.0.1,192.168.178.1,10.8.0.0/16\n" +
                    "${WebserviceConfig.IP_BLACKLIST_KEY}=80.234.0.0/16,2.95.255.126\n"
        )

        start(locations(userHome)).use { context ->
            val bans = context.getBean(UploadBans::class.java)
            for (whitelisted in listOf("172.9.0.1", "192.168.178.1", "10.8.3.4")) {
                assertTrue(bans.whitelisted(whitelisted), whitelisted)
            }
            for (blacklisted in listOf("80.234.1.2", "2.95.255.126")) {
                assertTrue(bans.blacklisted(blacklisted), blacklisted)
            }
            assertFalse(bans.whitelisted("203.0.113.7") || bans.blacklisted("203.0.113.7"))
        }
    }
}
