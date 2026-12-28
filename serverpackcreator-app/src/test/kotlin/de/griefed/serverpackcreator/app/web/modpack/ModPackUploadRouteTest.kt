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

import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceGate
import de.griefed.serverpackcreator.app.web.scan.UploadIntake
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test
import org.springframework.http.ResponseEntity
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.test.web.servlet.result.MockMvcResultMatchers
import org.springframework.test.web.servlet.setup.MockMvcBuilders

/**
 * Pins the upload routes' own part: the form is checked here, a valid upload is handed to the [UploadIntake] with its
 * form and the client's address as the container resolved it, and an upload's status is read back from the intake.
 * What the intake does with an upload is `UploadIntakeTest`'s.
 */
internal class ModPackUploadRouteTest {
    private val uploadIntake: UploadIntake = mockk()
    private val mockMvc: MockMvc = MockMvcBuilders
        .standaloneSetup(ModPackController(mockk(), mockk(), mockk(), MaintenanceGate(), uploadIntake))
        .build()

    private fun upload(content: ByteArray = "zipzipzip".toByteArray()): MockMultipartHttpServletRequestBuilder =
        MockMvcRequestBuilders.multipart("/api/v2/modpacks/upload")
            .file(MockMultipartFile("file", "pack.zip", "application/zip", content))
            .param("minecraftVersion", "1.20.1")
            .param("modloader", "Forge")
            .param("modloaderVersion", "47.2.0")
            .param("startArgs", "-Xmx4G")
            .param("clientMods", "oculus-")
            .param("whiteListMods", "lazydfu-")

    @Test
    fun aValidUploadIsHandedToTheIntakeWithItsFormAndTheClientsAddress() {
        every { uploadIntake.accept(any(), any(), any()) } returns
                ResponseEntity.accepted().body(UploadProgress("0f0f-1", UploadState.SCANNING, null))

        mockMvc.perform(upload().with { request -> request.apply { remoteAddr = "203.0.113.7" } })
            .andExpect(MockMvcResultMatchers.status().isAccepted)
            .andExpect(MockMvcResultMatchers.jsonPath("$.uploadId").value("0f0f-1"))
            .andExpect(MockMvcResultMatchers.jsonPath("$.state").value("SCANNING"))

        verify(exactly = 1) {
            uploadIntake.accept(
                match { part -> part.originalFilename == "pack.zip" },
                UploadForm("1.20.1", "Forge", "47.2.0", "-Xmx4G", "oculus-", "lazydfu-"),
                "203.0.113.7"
            )
        }
    }

    @Test
    fun anUploadTheFormRefusesNeverReachesTheIntake() {
        mockMvc.perform(upload(ByteArray(0)))
            .andExpect(MockMvcResultMatchers.status().isBadRequest)
            .andExpect(MockMvcResultMatchers.jsonPath("$.success").value(false))

        verify(exactly = 0) { uploadIntake.accept(any(), any(), any()) }
    }

    @Test
    fun anUploadsStatusIsReadFromTheIntake() {
        val stored = ZipResponse("Stored.", true, "mp1", "rc1", null, ModPackStatus.QUEUED)
        every { uploadIntake.progress("0f0f-1") } returns UploadProgress("0f0f-1", UploadState.STORED, stored)
        every { uploadIntake.progress("0a0a-2") } returns null

        mockMvc.perform(MockMvcRequestBuilders.get("/api/v2/modpacks/upload/0f0f-1"))
            .andExpect(MockMvcResultMatchers.status().isOk)
            .andExpect(MockMvcResultMatchers.jsonPath("$.state").value("STORED"))
            .andExpect(MockMvcResultMatchers.jsonPath("$.answer.modPackId").value("mp1"))
        mockMvc.perform(MockMvcRequestBuilders.get("/api/v2/modpacks/upload/0a0a-2"))
            .andExpect(MockMvcResultMatchers.status().isNotFound)
    }

    /** The upload allowance lives beside the status route, under `upload/`, and must never be read as an upload id. */
    @Test
    fun theStatusRouteLeavesTheAllowanceRouteAlone() {
        mockMvc.perform(MockMvcRequestBuilders.get("/api/v2/modpacks/upload/allowance"))
            .andExpect(MockMvcResultMatchers.status().isNotFound)

        verify(exactly = 0) { uploadIntake.progress(any()) }
    }

    /**
     * An upload id is a lowercase UUID, so the status route's pattern refuses anything else before the intake is asked:
     * an uppercase id names no upload, and garbage is a 404 rather than a lookup.
     */
    @Test
    fun anUppercaseOrGarbageIdNeverReachesTheIntake() {
        for (id in listOf("0F0F-1", "0f0f%201", "zz", "..%2F..%2Fallowance")) {
            mockMvc.perform(MockMvcRequestBuilders.get("/api/v2/modpacks/upload/$id"))
                .andExpect(MockMvcResultMatchers.status().isNotFound)
        }

        verify(exactly = 0) { uploadIntake.progress(any()) }
    }

    /**
     * The maintenance and upload-limit filters decide on the exact upload path, so an upload sent to it with a trailing
     * slash must not reach the controller either, or it would pass both filters unchecked.
     */
    @Test
    fun anUploadSentWithATrailingSlashNeverReachesTheController() {
        val trailing = MockMvcRequestBuilders.multipart("/api/v2/modpacks/upload/")
            .file(MockMultipartFile("file", "pack.zip", "application/zip", "zipzipzip".toByteArray()))
            .param("minecraftVersion", "1.20.1")
            .param("modloader", "Forge")
            .param("modloaderVersion", "47.2.0")
            .param("startArgs", "-Xmx4G")
            .param("clientMods", "oculus-")
            .param("whiteListMods", "lazydfu-")

        mockMvc.perform(trailing).andExpect(MockMvcResultMatchers.status().isNotFound)

        verify(exactly = 0) { uploadIntake.accept(any(), any(), any()) }
    }
}
