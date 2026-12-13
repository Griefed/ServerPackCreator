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

import com.fasterxml.jackson.databind.ObjectMapper
import de.griefed.serverpackcreator.app.web.assignEntityId
import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceGate
import de.griefed.serverpackcreator.app.web.scan.UploadIntake
import de.griefed.serverpackcreator.app.web.scan.admittingScreening
import de.griefed.serverpackcreator.app.web.serverpack.customizing.RunConfiguration
import de.griefed.serverpackcreator.app.web.serverpack.runconfiguration.RunConfigurationService
import de.griefed.serverpackcreator.app.web.storage.StorageException
import de.griefed.serverpackcreator.app.web.task.TaskExecutionServiceImpl
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.RequestBuilder
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.io.File
import java.time.Clock
import java.util.concurrent.Executor

/**
 * The answers an upload gets, pinned whole through the real controller, intake and commit with the services mocked:
 * accepted at once with its id, invalid, and once it has ended, stored or refused as a duplicate of a stored modpack.
 * Each body is compared field by field and by its set of keys. The answer an upload ends with is the one the upload
 * route used to give itself, so a client reading `answer` reads what it always read.
 */
class UploadResponsesTest {
    @TempDir
    lateinit var quarantine: File

    private val modpackService: ModPackService = mockk()
    private val runConfigurationService: RunConfigurationService = mockk()
    private val taskExecutionService: TaskExecutionServiceImpl = mockk()
    private val gate = MaintenanceGate()

    private val mockMvc: MockMvc by lazy {
        val commit = UploadCommit(modpackService, runConfigurationService, taskExecutionService, gate)
        val intake = UploadIntake(
            { part -> File(quarantine, "1-orig-${part.originalFilename}").apply { writeBytes(part.bytes) } },
            admittingScreening(),
            commit::commit,
            Executor { task -> task.run() },
            Clock.systemUTC()
        )
        MockMvcBuilders
            .standaloneSetup(
                ModPackController(modpackService, runConfigurationService, taskExecutionService, gate, intake)
            )
            .build()
    }

    private val answerKeys = setOf("message", "success", "modPackId", "runConfigId", "serverPackId", "status")
    private val progressKeys = setOf("uploadId", "state", "answer")

    private fun upload(content: ByteArray): MockMultipartHttpServletRequestBuilder =
        MockMvcRequestBuilders.multipart("/api/v2/modpacks/upload")
            .file(MockMultipartFile("file", "pack.zip", "application/zip", content))
            .param("minecraftVersion", "1.20.1")
            .param("modloader", "Forge")
            .param("modloaderVersion", "47.2.0")
            .param("startArgs", "")
            .param("clientMods", "")
            .param("whiteListMods", "")

    private fun runConfig(id: String) = RunConfiguration().apply { assignEntityId(this, id) }

    /** Performs [request] and returns its status and its body as a map. */
    private fun answer(request: RequestBuilder): Pair<Int, Map<String, Any?>> {
        val response = mockMvc.perform(request).andReturn().response
        @Suppress("UNCHECKED_CAST")
        val body = ObjectMapper().readValue(response.contentAsString, Map::class.java) as Map<String, Any?>
        return response.status to body
    }

    /** Uploads `zipzipzip`, checks the immediate answer, and returns the ended upload's progress. */
    private fun ended(): Map<String, Any?> {
        val (status, accepted) = answer(upload("zipzipzip".toByteArray()))
        assertEquals(202, status)
        assertEquals(progressKeys, accepted.keys)
        assertEquals("SCANNING", accepted["state"])
        assertNull(accepted["answer"])
        val progressRequest = MockMvcRequestBuilders.get("/api/v2/modpacks/upload/${accepted["uploadId"]}")
        val (progressStatus, progress) = answer(progressRequest)
        assertEquals(200, progressStatus)
        assertEquals(progressKeys, progress.keys)
        return progress
    }

    @Test
    fun anAcceptedUploadEndsStored() {
        every {
            runConfigurationService.createRunConfig(any(), any(), any(), any(), any(), any())
        } returns runConfig("rc")
        every { modpackService.saveLandedUpload(any()) } returns ModPack().apply { assignEntityId(this, "mp") }
        justRun { taskExecutionService.submitTaskInQueue(any()) }

        val progress = ended()

        assertEquals("STORED", progress["state"])
        @Suppress("UNCHECKED_CAST")
        val answer = progress["answer"] as Map<String, Any?>
        assertEquals(answerKeys, answer.keys)
        assertEquals(
            mapOf(
                "message" to "File is being stored and will be queued for checks.", "success" to true,
                "modPackId" to "mp", "runConfigId" to "rc", "serverPackId" to null, "status" to "QUEUED"
            ),
            answer
        )
    }

    @Test
    fun anInvalidUpload() {
        val (status, body) = answer(upload(ByteArray(0)))

        assertEquals(400, status)
        assertEquals(answerKeys, body.keys)
        assertEquals(
            mapOf(
                "message" to "Invalid ZIP-file, Minecraft version, Modloader or Modloader version configuration.",
                "success" to false, "modPackId" to null, "runConfigId" to null, "serverPackId" to null,
                "status" to "ERROR"
            ),
            body
        )
    }

    @Test
    fun anUploadDuplicatingAStoredModpackEndsRefused() {
        every {
            runConfigurationService.createRunConfig(any(), any(), any(), any(), any(), any())
        } returns runConfig("rc")
        every { modpackService.saveLandedUpload(any()) } throws
                StorageException("Modpack already exists. Not storing. Match found with hash abc in Pack (mp)", "mp")

        val progress = ended()

        assertEquals("REFUSED", progress["state"])
        @Suppress("UNCHECKED_CAST")
        val answer = progress["answer"] as Map<String, Any?>
        assertEquals(answerKeys, answer.keys)
        assertEquals(
            mapOf(
                "message" to "Modpack already exists. Not storing. Match found with hash abc in Pack (mp)",
                "success" to false, "modPackId" to "mp", "runConfigId" to "rc", "serverPackId" to null,
                "status" to "ERROR"
            ),
            answer
        )
    }
}
