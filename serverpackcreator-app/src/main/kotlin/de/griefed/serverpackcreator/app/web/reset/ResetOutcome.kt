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

import java.nio.file.Path
import java.time.Instant

/** What one reset did, for its log line and for the tests that pin it. */
data class ResetOutcome(
    /** When the reset closed the maintenance gate. */
    val startedAt: Instant,
    /** When it reopened it. */
    val finishedAt: Instant,
    /** Whether every request and cleanup inside the gate had left before anything was deleted. */
    val drained: Boolean,
    /** Queued generation tasks that were dropped. */
    val tasksDropped: Int,
    /** Whether a generation was still running when the wait ran out, and was cancelled. */
    val runningTaskCancelled: Boolean,
    /** What the database step removed, or `null` when it failed. */
    val database: DatabaseWipe?,
    /** Why the database step failed, or `null`. When it failed, no file was touched. */
    val databaseFailure: String?,
    /** What each storage directory went through; empty when the database step failed. */
    val directories: List<DirectoryWipe>,
    /** Every other step that failed, each with its reason: stopping or resuming the generation queue. */
    val failures: List<String> = emptyList()
) {
    /** Whether the reset did everything it set out to do. */
    val complete: Boolean get() = databaseFailure == null && failures.isEmpty() && directories.all { it.complete }
}

/** What the database step of a reset removed. */
data class DatabaseWipe(
    /** Documents removed, per collection name. */
    val documents: Map<String, Long>,
    /** Files removed from GridFS. */
    val gridFsFiles: Long
)

/** What a reset did to one storage directory. */
data class DirectoryWipe(
    /** The directory as configured. */
    val directory: Path,
    /** Entries deleted from it. */
    val removed: Int,
    /** Why the directory was left untouched, or `null` when it was emptied. */
    val refusal: String? = null,
    /** Each path that could not be deleted, with the reason. */
    val failures: List<String> = emptyList()
) {
    /** Whether the directory is now empty as intended. */
    val complete: Boolean get() = refusal == null && failures.isEmpty()
}
