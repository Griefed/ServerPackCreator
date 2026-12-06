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
import de.griefed.serverpackcreator.app.web.scan.UploadScreening
import de.griefed.serverpackcreator.app.web.serverpack.customizing.RunConfiguration
import de.griefed.serverpackcreator.app.web.serverpack.runconfiguration.RunConfigurationService
import de.griefed.serverpackcreator.app.web.task.TaskExecutionServiceImpl
import de.griefed.serverpackcreator.app.web.upload.UploadLimitFilter
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.context.annotation.AnnotatedBeanDefinitionReader
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.mock.web.MockMultipartFile
import org.springframework.mock.web.MockPart
import org.springframework.mock.web.MockServletContext
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.support.GenericWebApplicationContext
import org.springframework.web.multipart.MultipartResolver
import org.springframework.web.multipart.support.StandardServletMultipartResolver
import org.springframework.web.servlet.DispatcherServlet
import org.springframework.web.servlet.config.annotation.EnableWebMvc
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.function.Supplier
import kotlin.concurrent.thread

/**
 * Where the scan sits in an upload: after the cheap validation, before a run configuration is created or the archive
 * is stored, outside the maintenance gate, and with the client key the upload limit filter left on the request. A
 * refused upload creates, stores and queues nothing, and its part is deleted with the request.
 */
class ModPackControllerScanTest {
    private val modpackService: ModPackService = mockk()
    private val runConfigurationService: RunConfigurationService = mockk()
    private val taskExecutionService: TaskExecutionServiceImpl = mockk()
    private val screening: UploadScreening = mockk()
    private val gate = MaintenanceGate()
    private val controller = ModPackController(modpackService, runConfigurationService, taskExecutionService, gate, screening)
    private val mockMvc: MockMvc = MockMvcBuilders.standaloneSetup(controller).build()

    private val threat: ResponseEntity<ZipResponse> = ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT).body(
        ZipResponse("discarded", false, null, null, null, ModPackStatus.ERROR, UploadRejection.THREAT)
    )

    private fun acceptEveryUpload() {
        every { runConfigurationService.createRunConfig(any(), any(), any(), any(), any(), any()) } returns
                RunConfiguration().apply { assignEntityId(this, "rc") }
        every { modpackService.saveUploadedFile(any()) } returns ModPack().apply { assignEntityId(this, "mp") }
        justRun { taskExecutionService.submitTaskInQueue(any()) }
    }

    private fun upload(content: ByteArray = "zipzipzip".toByteArray()): MockMultipartHttpServletRequestBuilder =
        MockMvcRequestBuilders.multipart("/api/v2/modpacks/upload")
            .file(MockMultipartFile("file", "pack.zip", "application/zip", content))
            .param("minecraftVersion", "1.20.1")
            .param("modloader", "Forge")
            .param("modloaderVersion", "47.2.0")
            .param("startArgs", "")
            .param("clientMods", "")
            .param("whiteListMods", "")

    @Test
    fun aCleanUploadIsScreenedBeforeAnythingIsCreatedOrStored() {
        acceptEveryUpload()
        every { screening.screen(any(), any()) } returns null

        val response = mockMvc.perform(upload().requestAttr(UploadLimitFilter.CLIENT_KEY_ATTRIBUTE, "203.0.113.7"))
            .andReturn().response

        assertEquals(200, response.status, response.contentAsString)
        verifyOrder {
            screening.screen(any(), "203.0.113.7")
            runConfigurationService.createRunConfig(any(), any(), any(), any(), any(), any())
            modpackService.saveUploadedFile(any())
        }
    }

    @Test
    fun aRefusedUploadCreatesStoresAndQueuesNothing() {
        acceptEveryUpload()
        every { screening.screen(any(), any()) } returns threat

        val response = mockMvc.perform(upload()).andReturn().response

        assertEquals(422, response.status, response.contentAsString)
        assertTrue(response.contentAsString.contains("THREAT"), response.contentAsString)
        verify(exactly = 0) { runConfigurationService.createRunConfig(any(), any(), any(), any(), any(), any()) }
        verify(exactly = 0) { modpackService.saveUploadedFile(any()) }
        verify(exactly = 0) { taskExecutionService.submitTaskInQueue(any()) }
    }

    @Test
    fun withoutTheFiltersKeyTheContainersAddressStandsIn() {
        acceptEveryUpload()
        every { screening.screen(any(), any()) } returns null

        mockMvc.perform(upload().with { request -> request.remoteAddr = "::ffff:203.0.113.7"; request })

        verify { screening.screen(any(), "203.0.113.7") }
    }

    @Test
    fun anUploadTheValidationRefusesIsNotScanned() {
        every { screening.screen(any(), any()) } returns null

        val response = mockMvc.perform(upload(ByteArray(0))).andReturn().response

        assertEquals(400, response.status)
        verify(exactly = 0) { screening.screen(any(), any()) }
    }

    /** A scan takes minutes on a large modpack, so it must not hold the gate a reset waits on. */
    @Test
    fun theScanRunsOutsideTheMaintenanceGate() {
        acceptEveryUpload()
        val scanning = CountDownLatch(1)
        val finishScan = CountDownLatch(1)
        every { screening.screen(any(), any()) } answers {
            scanning.countDown()
            finishScan.await(10, TimeUnit.SECONDS)
            null
        }
        val request = thread { mockMvc.perform(upload()) }
        assertTrue(scanning.await(10, TimeUnit.SECONDS), "the upload was never screened")

        val drained = gate.closeFor(Duration.ofSeconds(1)) { everyoneLeft -> everyoneLeft }

        finishScan.countDown()
        request.join()
        assertEquals(true, drained, "a reset waited on an upload that was only being scanned")
    }

    /** Spring MVC's own infrastructure, and nothing of Spring Boot. */
    @Configuration
    @EnableWebMvc
    class MvcOnly

    /** A part that records whether the request deleted it. */
    private class RecordingPart(content: ByteArray) : MockPart("file", "pack.zip", content) {
        @Volatile
        var deleted = false

        override fun delete() {
            deleted = true
        }
    }

    @Test
    fun aThreatsPartDoesNotOutliveTheRequest() {
        acceptEveryUpload()
        every { screening.screen(any(), any()) } returns threat
        val context = GenericWebApplicationContext(MockServletContext())
        AnnotatedBeanDefinitionReader(context).register(MvcOnly::class.java)
        context.registerBean(
            DispatcherServlet.MULTIPART_RESOLVER_BEAN_NAME, MultipartResolver::class.java,
            Supplier { StandardServletMultipartResolver() }
        )
        context.registerBean(ModPackController::class.java, Supplier { controller })
        context.refresh()
        val part = RecordingPart("zipzipzip".toByteArray())

        context.use {
            val response = MockMvcBuilders.webAppContextSetup(context).build().perform(
                MockMvcRequestBuilders.post("/api/v2/modpacks/upload")
                    .contentType("multipart/form-data; boundary=spc")
                    .param("minecraftVersion", "1.20.1")
                    .param("modloader", "Forge")
                    .param("modloaderVersion", "47.2.0")
                    .param("startArgs", "")
                    .param("clientMods", "")
                    .param("whiteListMods", "")
                    .with { request -> request.addPart(part); request }
            ).andReturn().response

            assertEquals(422, response.status, response.contentAsString)
        }
        assertTrue(part.deleted, "the threat's part was left behind")
    }
}
