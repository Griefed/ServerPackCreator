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
package de.griefed.serverpackcreator.app.web.task

import java.time.Duration


/**
 * The generation queue, behind an interface so the web layer neither knows nor cares that it is backed by a
 * single worker. Submitting is fire-and-forget: progress comes back as `QueueEvent`s, not as a return value.
 */
interface TaskExecutionService : QueueOccupancy {
    /** Queue one generation. Returns immediately; watch the events for what happens next. */
    fun submitTaskInQueue(taskDetail: TaskDetail)

    /**
     * Queue a newly requested build, unless the same modpack with the same run configuration is already queued or
     * running, maintenance holds the queue, the queue is full, or [isBuilt], asked once the build's place is reserved,
     * finds it generated already. Says which.
     */
    fun admit(taskDetail: TaskDetail, isBuilt: (TaskDetail) -> Boolean = { false }): QueueAdmission

    /** How many tasks are waiting, for the dashboard. */
    fun getQueueSize(): Int



    /** What is currently queued, so an operator can see the backlog rather than just its size. */
    fun getQueueDetails(): List<TaskDetail>

    /** Stop admitting tasks and drop every waiting one, for maintenance. Returns how many were dropped. */
    fun pause(): Int

    /** Wait up to [timeout] for the task being run to finish; whether it did. */
    fun awaitIdle(timeout: Duration): Boolean

    /**
     * Cancel the task being run: it finishes in the background and from then on writes nothing and leaves nothing
     * behind. Returns whether a task was running.
     */
    fun cancelRunning(): Boolean

    /** Admit tasks again after [pause]. */
    fun resume()
}