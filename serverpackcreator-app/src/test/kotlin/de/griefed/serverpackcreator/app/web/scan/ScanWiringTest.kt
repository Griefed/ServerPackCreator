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
package de.griefed.serverpackcreator.app.web.scan

import com.fasterxml.jackson.databind.ObjectMapper
import de.griefed.serverpackcreator.api.settings.WebserviceConfig
import de.griefed.serverpackcreator.app.web.WebService
import de.griefed.serverpackcreator.app.web.shippedProperties
import de.griefed.serverpackcreator.app.web.upload.InMemoryAdmissionStore
import de.griefed.serverpackcreator.app.web.upload.UploadAdmissionStore
import de.griefed.serverpackcreator.app.web.upload.UploadBanStore
import de.griefed.serverpackcreator.app.web.upload.UploadBans
import de.griefed.serverpackcreator.app.web.upload.UploadLimitConfiguration
import org.junit.jupiter.api.AfterEach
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
import org.springframework.mock.web.MockMultipartFile
import java.io.File
import java.nio.file.Path

/**
 * How the scanner and the bans get their settings, asked of a real Spring application over the property files the
 * webservice reads: shipped, the scan is off and a threat would ban; an override reaches the scanner, down to the host
 * and port it talks to.
 */
class ScanWiringTest {

    @TempDir
    lateinit var tempDir: Path

    private val clamd = FakeClamd()

    @AfterEach
    fun stop() {
        clamd.close()
    }

    /** The scan, the limit and the bans, and nothing else of the application. */
    @Configuration
    @Import(ScanConfiguration::class, UploadLimitConfiguration::class)
    class ScanOnly {
        @Bean
        fun uploadAdmissionStore(): UploadAdmissionStore = InMemoryAdmissionStore()

        @Bean
        fun uploadBanStore(): UploadBanStore = InMemoryBanStore()

        @Bean
        fun objectMapper(): ObjectMapper = ObjectMapper()
    }

    private fun start(vararg args: String): ConfigurableApplicationContext =
        SpringApplicationBuilder(ScanOnly::class.java)
            .web(WebApplicationType.NONE)
            .bannerMode(Banner.Mode.OFF)
            .logStartupInfo(false)
            .run(*args)

    @Test
    fun shippedTheScanIsOffAndAThreatWouldBan() {
        val userHome = tempDir.resolve("user-home").toFile().apply { mkdirs() }
        val locations = WebService.configLocationArgument(
            shippedProperties(tempDir), tempDir.resolve("overrides.properties").toFile(), userHome
        )

        start(locations).use { context ->
            for ((key, value) in listOf(
                WebserviceConfig.SCAN_ENABLED_KEY to "false", WebserviceConfig.SCAN_HOST_KEY to "localhost",
                WebserviceConfig.SCAN_PORT_KEY to "3310", WebserviceConfig.SCAN_TIMEOUT_KEY to "900",
                WebserviceConfig.SCAN_FAIL_OPEN_KEY to "false", WebserviceConfig.SCAN_CONCURRENCY_KEY to "10",
                WebserviceConfig.BAN_UPLOADER_KEY to "true"
            )) {
                assertEquals(value, context.environment.getProperty(key), key)
            }
            assertFalse(context.getBean(UploadScanner::class.java).enabled, "the shipped default scans uploads")
            assertTrue(context.getBean(UploadBans::class.java).enabled, "the shipped default does not ban")
        }
    }

    @Test
    fun anOverrideReachesTheScannerDownToItsHostAndPort() {
        val userHome = tempDir.resolve("user-home").toFile().apply { mkdirs() }
        File(userHome, "serverpackcreator.properties").writeText(
            "${WebserviceConfig.SCAN_ENABLED_KEY}=true\n" +
                    "${WebserviceConfig.SCAN_HOST_KEY}=127.0.0.1\n" +
                    "${WebserviceConfig.SCAN_PORT_KEY}=${clamd.port}\n" +
                    "${WebserviceConfig.BAN_UPLOADER_KEY}=false\n"
        )
        val locations = WebService.configLocationArgument(
            shippedProperties(tempDir), tempDir.resolve("overrides.properties").toFile(), userHome
        )

        start(locations).use { context ->
            val scanner = context.getBean(UploadScanner::class.java)
            assertTrue(scanner.enabled)
            assertEquals(ScanOutcome.Clean, scanner.scan(MockMultipartFile("file", "pack.zip", "application/zip", ByteArray(8))))
            assertEquals(1, clamd.connections.get(), "the scan did not reach the configured clamd")
            assertFalse(context.getBean(UploadBans::class.java).enabled, "the override did not switch bans off")
        }
    }
}
