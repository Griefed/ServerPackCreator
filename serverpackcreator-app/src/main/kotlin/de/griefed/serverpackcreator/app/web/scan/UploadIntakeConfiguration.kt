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

import de.griefed.serverpackcreator.api.ApiProperties
import de.griefed.serverpackcreator.api.settings.WebserviceConfig
import de.griefed.serverpackcreator.app.web.modpack.ModPackService
import de.griefed.serverpackcreator.app.web.modpack.UploadCommit
import de.griefed.serverpackcreator.app.web.webserviceConfigOf
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment
import java.io.File
import java.time.Clock
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Builds the intake an upload waits in for its scan, and the workers it is scanned and stored on. */
@Configuration
class UploadIntakeConfiguration {

    /**
     * The workers uploads are scanned on, as many as clamd may take scans at once, with room for [WAITING_PER_WORKER]
     * times as many uploads to wait. Each waiting upload holds a file in the quarantine, so one arriving beyond that is
     * refused, which bounds the disk they take.
     */
    @Bean(destroyMethod = "shutdownNow")
    fun uploadScanExecutor(environment: Environment): ThreadPoolExecutor {
        val workers = webserviceConfigOf(environment, WebserviceConfig.SCAN_CONCURRENCY_KEY).scanMaxConcurrent
        return ThreadPoolExecutor(
            workers, workers, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(workers * WAITING_PER_WORKER),
            Thread.ofPlatform().name("upload-scan-", 0).daemon(true).factory()
        )
    }

    /**
     * The intake, quarantining uploads in [QUARANTINE_DIRECTORY] inside the home directory, emptied at startup, within
     * the quarantine's budget and free-space floor.
     */
    @Bean
    fun uploadIntake(
        screening: UploadScreening,
        commit: UploadCommit,
        modpackService: ModPackService,
        apiProperties: ApiProperties,
        uploadScanExecutor: ThreadPoolExecutor,
        environment: Environment
    ): UploadIntake {
        val quarantine = UploadQuarantine.prepare(File(apiProperties.homeDirectory, QUARANTINE_DIRECTORY).toPath())
        val settings = webserviceConfigOf(
            environment, WebserviceConfig.QUARANTINE_BUDGET_KEY, WebserviceConfig.QUARANTINE_FLOOR_KEY
        )
        val room = QuarantineRoom(quarantine, settings.quarantineBudgetMb * MIB, settings.quarantineFloorMb * MIB)
        return UploadIntake(
            { part -> modpackService.landUpload(part, quarantine).orElse(null) },
            screening,
            commit::commit,
            uploadScanExecutor,
            Clock.systemUTC(),
            room::admits
        )
    }

    /** How many uploads may wait, and where they wait. */
    companion object {
        /** How many uploads may wait per worker before the next is refused. */
        const val WAITING_PER_WORKER = 4

        /** The directory inside the home directory uploads wait in for their scan. */
        const val QUARANTINE_DIRECTORY = "quarantine"

        /** Bytes in a MiB, the unit the quarantine's settings are given in. */
        private const val MIB = 1024L * 1024L
    }
}
