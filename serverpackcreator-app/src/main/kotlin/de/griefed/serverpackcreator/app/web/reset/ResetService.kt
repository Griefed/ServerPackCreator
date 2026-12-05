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

import de.griefed.serverpackcreator.api.ApiProperties
import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceGate
import de.griefed.serverpackcreator.app.web.task.TaskExecutionService
import org.apache.logging.log4j.kotlin.cachedLoggerOf
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * Wipes everything the webservice has produced: every modpack, server pack, run configuration, download record,
 * error entry and queue event, every GridFS file, and the contents of the modpack and server-pack directories.
 * Manifests, version caches and every document on [ResetCollections.KEEP] survive.
 *
 * It holds the maintenance gate throughout, so uploads, generation requests and the cleanups wait. Before deleting
 * anything it pauses the generation queue, dropping waiting tasks, waits a bounded time for the running step, and
 * cancels it if that runs out. The database goes first and the files second, and a database failure leaves every file
 * in place: a database without rows is what a finished reset looks like, while files without rows would be refused by
 * the file cleanup's own guard. Each step is idempotent, so the next reset completes what a failed one left.
 */
@Service
class ResetService(
    private val gate: MaintenanceGate,
    private val queue: TaskExecutionService,
    private val store: ResetStore,
    private val apiProperties: ApiProperties,
    private val clock: Clock,
    private val storageWipe: StorageWipe
) {
    private val log by lazy { cachedLoggerOf(this.javaClass) }

    /** The constructor Spring uses: the system clock, and the user's home as the operating system reports it. */
    @Autowired
    constructor(
        gate: MaintenanceGate,
        queue: TaskExecutionService,
        store: ResetStore,
        apiProperties: ApiProperties
    ) : this(gate, queue, store, apiProperties, Clock.systemDefaultZone(), StorageWipe())

    /** Run one reset; `null` when another maintenance task holds the gate. */
    fun reset(): ResetOutcome? {
        val startedAt = clock.instant()
        log.info("Resetting the webservice.")
        val outcome = gate.closeFor(DRAIN_TIMEOUT) { drained ->
            val dropped = queue.pause()
            try {
                val cancelled = if (queue.awaitIdle(RUNNING_TASK_TIMEOUT)) false else queue.cancelRunning()
                wipe(startedAt, drained, dropped, cancelled)
            } finally {
                queue.resume()
            }
        }
        if (outcome == null) {
            log.warn("Skipping the reset: another maintenance task holds the gate.")
        } else {
            report(outcome)
        }
        return outcome
    }

    private fun wipe(startedAt: Instant, drained: Boolean, dropped: Int, cancelled: Boolean): ResetOutcome {
        val database = try {
            store.wipe(ResetCollections.WIPE)
        } catch (failure: RuntimeException) {
            log.error("The reset could not empty the database; no file was touched.", failure)
            return ResetOutcome(
                startedAt, clock.instant(), drained, dropped, cancelled,
                database = null,
                databaseFailure = failure.message ?: failure.javaClass.name,
                directories = emptyList()
            )
        }
        val home = apiProperties.homeDirectory.toPath()
        val directories = listOf(apiProperties.modpacksDirectory, apiProperties.serverPacksDirectory)
            .map { directory -> storageWipe.wipe(directory.toPath(), home) }
        return ResetOutcome(startedAt, clock.instant(), drained, dropped, cancelled, database, null, directories)
    }

    private fun report(outcome: ResetOutcome) {
        if (!outcome.drained) {
            log.warn("The reset waited $DRAIN_TIMEOUT for uploads and cleanups already running, and went ahead without them.")
        }
        if (outcome.runningTaskCancelled) {
            log.warn("A generation still running after $RUNNING_TASK_TIMEOUT was cancelled; it finishes in the background and its result is discarded.")
        }
        for (directory in outcome.directories) {
            directory.refusal?.let { reason -> log.error("The reset refused to empty ${directory.directory}: $reason.") }
            for (failure in directory.failures) {
                log.error("The reset could not delete $failure")
            }
        }
        val removed = outcome.database?.let { database ->
            "${database.documents.values.sum()} document(s), ${database.gridFsFiles} GridFS file(s), " +
                    "${outcome.directories.sumOf { it.removed }} stored file(s) and director(ies)"
        } ?: "nothing"
        if (outcome.complete) {
            log.info("Reset complete: removed $removed, dropped ${outcome.tasksDropped} queued task(s).")
        } else {
            log.error("Reset INCOMPLETE: removed $removed. The next reset retries; see the errors above.")
        }
    }

    companion object {
        /** How long a reset waits for requests and cleanups already inside the gate. */
        val DRAIN_TIMEOUT: Duration = Duration.ofMinutes(1)

        /** How long it waits for a running generation step before cancelling it. */
        val RUNNING_TASK_TIMEOUT: Duration = Duration.ofMinutes(5)
    }
}
