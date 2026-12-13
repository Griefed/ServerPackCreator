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
package de.griefed.serverpackcreator.app.web.modpack

import de.griefed.serverpackcreator.app.web.assignEntityId
import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceGate
import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceRefusal
import de.griefed.serverpackcreator.app.web.serverpack.customizing.RunConfiguration
import de.griefed.serverpackcreator.app.web.serverpack.runconfiguration.RunConfigurationService
import de.griefed.serverpackcreator.app.web.storage.StorageException
import de.griefed.serverpackcreator.app.web.task.TaskExecutionServiceImpl
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.http.HttpHeaders
import java.io.File
import java.time.Duration

/**
 * Pins what storing an upload the scan let through answers: stored with its generation queued, the storing's own
 * refusal naming the modpack a duplicate matched, and nothing written while maintenance runs.
 */
internal class UploadCommitTest {
    private val modpackService: ModPackService = mockk()
    private val runConfigurationService: RunConfigurationService = mockk()
    private val taskExecutionService: TaskExecutionServiceImpl = mockk()
    private val gate = MaintenanceGate()
    private val commit = UploadCommit(modpackService, runConfigurationService, taskExecutionService, gate)
    private val form = UploadForm("1.20.1", "Forge", "47.2.0", "", "", "")

    /** Never read: the storing is mocked. */
    private val landed = File("1-orig-pack.zip")

    private fun runConfig(id: String) = RunConfiguration().apply { assignEntityId(this, id) }

    @Test
    fun anUploadIsStoredAndItsGenerationQueued() {
        every {
            runConfigurationService.createRunConfig("1.20.1", "Forge", "47.2.0", "", "", "")
        } returns runConfig("runconfig1")
        every { modpackService.saveLandedUpload(landed) } returns ModPack().apply { assignEntityId(this, "modpack1") }
        justRun { taskExecutionService.submitTaskInQueue(any()) }

        val answer = commit.commit(landed, form)

        assertEquals(200, answer.statusCode.value())
        assertEquals(
            ZipResponse(
                "File is being stored and will be queued for checks.", true, "modpack1", "runconfig1", null,
                ModPackStatus.QUEUED
            ),
            answer.body
        )
        verify(exactly = 1) { taskExecutionService.submitTaskInQueue(any()) }
    }

    @Test
    fun aDuplicateIsAnsweredWithTheModpackItMatchedAndQueuesNothing() {
        every {
            runConfigurationService.createRunConfig(any(), any(), any(), any(), any(), any())
        } returns runConfig("rc")
        every { modpackService.saveLandedUpload(landed) } throws
                StorageException("Modpack already exists. Not storing. Match found with hash abc in Pack (mp)", "mp")

        val answer = commit.commit(landed, form)

        assertEquals(400, answer.statusCode.value())
        assertEquals(
            ZipResponse(
                "Modpack already exists. Not storing. Match found with hash abc in Pack (mp)", false, "mp", "rc", null,
                ModPackStatus.ERROR
            ),
            answer.body
        )
        verify(exactly = 0) { taskExecutionService.submitTaskInQueue(any()) }
    }

    /**
     * An upload whose scan ends while maintenance holds the gate is refused with the same 503 the filter gives, and
     * writes nothing: no run configuration, no stored archive, no queued task.
     */
    @Test
    fun anUploadEndingDuringMaintenanceIsRefusedAndWritesNothing() {
        every {
            runConfigurationService.createRunConfig(any(), any(), any(), any(), any(), any())
        } returns runConfig("rc")
        every { modpackService.saveLandedUpload(any()) } returns ModPack().apply { assignEntityId(this, "modpack1") }
        justRun { taskExecutionService.submitTaskInQueue(any()) }

        gate.closeFor(Duration.ofSeconds(1)) {
            val answer = commit.commit(landed, form)
            assertEquals(503, answer.statusCode.value())
            assertEquals(
                MaintenanceRefusal.RETRY_AFTER_SECONDS.toString(), answer.headers.getFirst(HttpHeaders.RETRY_AFTER)
            )
            assertEquals(MaintenanceRefusal.MESSAGE, answer.body?.message)
            true
        }

        verify(exactly = 0) { runConfigurationService.createRunConfig(any(), any(), any(), any(), any(), any()) }
        verify(exactly = 0) { modpackService.saveLandedUpload(any()) }
        verify(exactly = 0) { taskExecutionService.submitTaskInQueue(any()) }
    }
}
