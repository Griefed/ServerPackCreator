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
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration

/**
 * Wipes everything the webservice has produced: every modpack, server pack, run configuration, download record,
 * error entry and queue event, every GridFS file, and the contents of the modpack and server-pack directories.
 * Manifests, version caches and every document on [ResetCollections.KEEP] survive.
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

    /** The constructor Spring uses: the system clock, and the user's home as the operating system reports it. */
    @Autowired
    constructor(
        gate: MaintenanceGate,
        queue: TaskExecutionService,
        store: ResetStore,
        apiProperties: ApiProperties
    ) : this(gate, queue, store, apiProperties, Clock.systemDefaultZone(), StorageWipe())

    /** Run one reset; `null` when another maintenance task holds the gate. */
    fun reset(): ResetOutcome? = ResetOutcome(
        startedAt = clock.instant(),
        finishedAt = clock.instant(),
        drained = true,
        tasksDropped = 0,
        runningTaskCancelled = false,
        database = DatabaseWipe(emptyMap(), 0),
        databaseFailure = null,
        directories = emptyList()
    )

    companion object {
        /** How long a reset waits for requests and cleanups already inside the gate. */
        val DRAIN_TIMEOUT: Duration = Duration.ofMinutes(1)

        /** How long it waits for a running generation step before cancelling it. */
        val RUNNING_TASK_TIMEOUT: Duration = Duration.ofMinutes(5)
    }
}
