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
 *
 * Work still inside the gate when the drain runs out does not stop the reset, because what it would keep is about
 * to be wiped anyway; the summary says so, since what that work stores afterwards stays. A step that throws is
 * recorded in the outcome rather than ending the reset, which still reports, resumes the queue and opens the gate.
 */
@Service
class ResetService(
    private val gate: MaintenanceGate,
    private val queue: TaskExecutionService,
    private val store: ResetStore,
    private val apiProperties: ApiProperties,
    private val clock: Clock,
    private val storageWipe: StorageWipe,
    private val drainTimeout: Duration = DRAIN_TIMEOUT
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
        val outcome = gate.closeFor(drainTimeout) { drained -> resetWithin(startedAt, drained) }
        if (outcome == null) {
            log.warn("Skipping the reset: another maintenance task holds the gate.")
        } else {
            report(outcome)
        }
        return outcome
    }

    /**
     * The reset inside the closed gate. A step that throws is recorded and the next one still runs, and the queue is
     * resumed whatever happened, so every failure reaches the outcome and its report.
     */
    private fun resetWithin(startedAt: Instant, drained: Boolean): ResetOutcome {
        val failures = mutableListOf<String>()
        val dropped = attempt("pause the generation queue", failures) { queue.pause() } ?: 0
        val cancelled = attempt("stop the running generation", failures) {
            if (queue.awaitIdle(RUNNING_TASK_TIMEOUT)) false else queue.cancelRunning()
        } ?: false
        val wiped = try {
            wipe()
        } finally {
            attempt("resume the generation queue", failures) { queue.resume() }
        }
        return ResetOutcome(
            startedAt, clock.instant(), drained, dropped, cancelled,
            wiped.database, wiped.databaseFailure, wiped.directories, failures.toList()
        )
    }

    /** [step]'s result, or `null` after logging the failure and adding it to [failures]. */
    private fun <T> attempt(action: String, failures: MutableList<String>, step: () -> T): T? = try {
        step()
    } catch (failure: Exception) {
        if (failure is InterruptedException) {
            Thread.currentThread().interrupt()
        }
        log.error("The reset could not $action.", failure)
        failures += "could not $action: ${failure.message ?: failure.javaClass.name}"
        null
    }

    /** What the database and the storage directories went through; a failed database step leaves every file alone. */
    private data class Wiped(
        val database: DatabaseWipe?,
        val databaseFailure: String?,
        val directories: List<DirectoryWipe>
    )

    private fun wipe(): Wiped {
        val database = try {
            store.wipe(ResetCollections.WIPE)
        } catch (failure: RuntimeException) {
            log.error("The reset could not empty the database; no file was touched.", failure)
            return Wiped(null, failure.message ?: failure.javaClass.name, emptyList())
        }
        val home = apiProperties.homeDirectory.toPath()
        val directories = listOf(apiProperties.modpacksDirectory, apiProperties.serverPacksDirectory).map { directory ->
            val path = directory.toPath()
            try {
                storageWipe.wipe(path, home)
            } catch (failure: Exception) {
                log.error("The reset could not empty $path.", failure)
                DirectoryWipe(path, 0, null, listOf("$path: ${failure.message ?: failure.javaClass.name}"))
            }
        }
        return Wiped(database, null, directories)
    }

    private fun report(outcome: ResetOutcome) {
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
        val undrained = if (outcome.drained) "" else " It went ahead after waiting $drainTimeout for uploads and " +
                "cleanups still running, so anything they store from now on stays until the next reset."
        when {
            !outcome.complete ->
                log.error("Reset INCOMPLETE: removed $removed. The next reset retries; see the errors above.$undrained")
            !outcome.drained ->
                log.warn("Reset complete: removed $removed, dropped ${outcome.tasksDropped} queued task(s).$undrained")
            else -> log.info("Reset complete: removed $removed, dropped ${outcome.tasksDropped} queued task(s).")
        }
    }

    companion object {
        /** How long a reset waits for requests and cleanups already inside the gate. */
        val DRAIN_TIMEOUT: Duration = Duration.ofMinutes(1)

        /** How long it waits for a running generation step before cancelling it. */
        val RUNNING_TASK_TIMEOUT: Duration = Duration.ofMinutes(5)
    }
}
