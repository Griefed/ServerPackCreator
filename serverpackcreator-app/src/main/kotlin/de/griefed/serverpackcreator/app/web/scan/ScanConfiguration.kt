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

import de.griefed.serverpackcreator.api.settings.WebserviceConfig
import de.griefed.serverpackcreator.app.web.upload.UploadBans
import de.griefed.serverpackcreator.app.web.webserviceConfigOf
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment
import java.time.Duration

/** Builds the scanner and the screening from the webservice's settings. */
@Configuration
class ScanConfiguration {

    /** The scanner, talking to the configured clamd. */
    @Bean
    fun uploadScanner(environment: Environment): UploadScanner {
        val settings = webserviceConfigOf(
            environment,
            WebserviceConfig.SCAN_ENABLED_KEY, WebserviceConfig.SCAN_HOST_KEY, WebserviceConfig.SCAN_PORT_KEY,
            WebserviceConfig.SCAN_TIMEOUT_KEY, WebserviceConfig.SCAN_CONCURRENCY_KEY
        )
        val client = ClamdClient(
            settings.scanHost, settings.scanPort, Duration.ofSeconds(settings.scanTimeoutSeconds.toLong())
        )
        return UploadScanner(settings.scanEnabled, client, settings.scanMaxConcurrent, SLOT_WAIT)
    }

    /** The screening every upload passes before it is stored. */
    @Bean
    fun uploadScreening(scanner: UploadScanner, bans: UploadBans, environment: Environment): UploadScreening {
        val settings = webserviceConfigOf(environment, WebserviceConfig.SCAN_FAIL_OPEN_KEY)
        return UploadScreening(scanner, bans, settings.scanFailOpen)
    }

    /** How long an upload waits for a free scan before clamd counts as unavailable. */
    companion object {
        /** Long enough to ride out a burst, short enough that a full scanner answers rather than hangs. */
        val SLOT_WAIT: Duration = Duration.ofSeconds(5)
    }
}
