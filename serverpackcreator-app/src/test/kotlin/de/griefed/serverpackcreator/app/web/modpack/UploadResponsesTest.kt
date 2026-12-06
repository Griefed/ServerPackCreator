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

import de.griefed.serverpackcreator.app.web.scan.admittingScreening
import com.fasterxml.jackson.databind.ObjectMapper
import de.griefed.serverpackcreator.app.web.assignEntityId
import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceGate
import de.griefed.serverpackcreator.app.web.serverpack.customizing.RunConfiguration
import de.griefed.serverpackcreator.app.web.serverpack.runconfiguration.RunConfigurationService
import de.griefed.serverpackcreator.app.web.storage.StorageException
import de.griefed.serverpackcreator.app.web.task.TaskExecutionServiceImpl
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders

/**
 * The three answers an upload gets today, pinned whole: accepted, invalid, and a duplicate of a stored modpack. Each body
 * is compared field by field and by its set of keys, so anything added to the upload path later must leave these three
 * answers exactly as they are.
 */
class UploadResponsesTest {
    private val modpackService: ModPackService = mockk()
    private val runConfigurationService: RunConfigurationService = mockk()
    private val taskExecutionService: TaskExecutionServiceImpl = mockk()
    private val mockMvc: MockMvc = MockMvcBuilders
        .standaloneSetup(ModPackController(
            modpackService, runConfigurationService, taskExecutionService, MaintenanceGate(), admittingScreening()
        ))
        .build()

    private val responseKeys = setOf("message", "success", "modPackId", "runConfigId", "serverPackId", "status")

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
    private fun answer(request: MockMultipartHttpServletRequestBuilder): Pair<Int, Map<String, Any?>> {
        val response = mockMvc.perform(request).andReturn().response
        @Suppress("UNCHECKED_CAST")
        return response.status to (ObjectMapper().readValue(response.contentAsString, Map::class.java) as Map<String, Any?>)
    }

    @Test
    fun anAcceptedUpload() {
        every { runConfigurationService.createRunConfig(any(), any(), any(), any(), any(), any()) } returns runConfig("rc")
        every { modpackService.saveUploadedFile(any()) } returns ModPack().apply { assignEntityId(this, "mp") }
        justRun { taskExecutionService.submitTaskInQueue(any()) }

        val (status, body) = answer(upload("zipzipzip".toByteArray()))

        assertEquals(200, status)
        assertEquals(responseKeys, body.keys)
        assertEquals(
            mapOf(
                "message" to "File is being stored and will be queued for checks.", "success" to true,
                "modPackId" to "mp", "runConfigId" to "rc", "serverPackId" to null, "status" to "QUEUED"
            ),
            body
        )
    }

    @Test
    fun anInvalidUpload() {
        val (status, body) = answer(upload(ByteArray(0)))

        assertEquals(400, status)
        assertEquals(responseKeys, body.keys)
        assertEquals(
            mapOf(
                "message" to "Invalid ZIP-file, Minecraft version, Modloader or Modloader version configuration.",
                "success" to false, "modPackId" to null, "runConfigId" to null, "serverPackId" to null, "status" to "ERROR"
            ),
            body
        )
    }

    @Test
    fun anUploadDuplicatingAStoredModpack() {
        every { runConfigurationService.createRunConfig(any(), any(), any(), any(), any(), any()) } returns runConfig("rc")
        every { modpackService.saveUploadedFile(any()) } throws
                StorageException("Modpack already exists. Not storing. Match found with hash abc in Pack (mp)", "mp")

        val (status, body) = answer(upload("zipzipzip".toByteArray()))

        assertEquals(400, status)
        assertEquals(responseKeys, body.keys)
        assertEquals(
            mapOf(
                "message" to "Modpack already exists. Not storing. Match found with hash abc in Pack (mp)",
                "success" to false, "modPackId" to "mp", "runConfigId" to "rc", "serverPackId" to null, "status" to "ERROR"
            ),
            body
        )
    }
}
