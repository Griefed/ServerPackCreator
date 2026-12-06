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
package de.griefed.serverpackcreator.app.web.upload

import de.griefed.serverpackcreator.app.web.scan.InMemoryBanStore
import de.griefed.serverpackcreator.app.web.scan.admittingScreening
import com.fasterxml.jackson.databind.ObjectMapper
import de.griefed.serverpackcreator.app.web.assignEntityId
import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceGate
import de.griefed.serverpackcreator.app.web.modpack.ModPack
import de.griefed.serverpackcreator.app.web.modpack.ModPackController
import de.griefed.serverpackcreator.app.web.modpack.ModPackService
import de.griefed.serverpackcreator.app.web.serverpack.customizing.RunConfiguration
import de.griefed.serverpackcreator.app.web.serverpack.runconfiguration.RunConfigurationService
import de.griefed.serverpackcreator.app.web.task.TaskExecutionServiceImpl
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import jakarta.servlet.http.HttpServletRequest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.context.annotation.AnnotatedBeanDefinitionReader
import org.springframework.context.annotation.Configuration
import org.springframework.mock.web.MockPart
import org.springframework.mock.web.MockServletContext
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.support.GenericWebApplicationContext
import org.springframework.web.multipart.MultipartHttpServletRequest
import org.springframework.web.multipart.MultipartResolver
import org.springframework.web.multipart.support.StandardServletMultipartResolver
import org.springframework.web.servlet.DispatcherServlet
import org.springframework.web.servlet.config.annotation.EnableWebMvc
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.Supplier

/**
 * A refused upload never reaches `MultipartResolver.resolveMultipart`, which `DispatcherServlet` calls before any
 * interceptor or controller runs: moving the check into either lets the resolver run first, and fails here.
 *
 * A plain MVC context with the real [ModPackController], a counting resolver and the filter, rather than a Spring Boot
 * context with a bean override, which would cost a whole extra boot. Requests are sent as raw multipart rather than with
 * `multipart()`, whose request arrives already resolved and would skip the resolver entirely.
 */
class UploadLimitMultipartTest {

    /** The real resolver, counting how often `DispatcherServlet` hands it a request. */
    private class CountingMultipartResolver : StandardServletMultipartResolver() {
        val resolved = AtomicInteger()

        override fun resolveMultipart(request: HttpServletRequest): MultipartHttpServletRequest {
            resolved.incrementAndGet()
            return super.resolveMultipart(request)
        }
    }

    /** Spring MVC's own infrastructure, and nothing of Spring Boot. */
    @Configuration
    @EnableWebMvc
    class MvcOnly

    private val resolver = CountingMultipartResolver()
    private val modpackService: ModPackService = mockk()
    private val runConfigurationService: RunConfigurationService = mockk()
    private val taskExecutionService: TaskExecutionServiceImpl = mockk()
    private val clock = MutableClock(on27th("11:55:00"))
    private val store = InMemoryAdmissionStore()
    private val context = GenericWebApplicationContext(MockServletContext())

    private val mockMvc: MockMvc by lazy {
        AnnotatedBeanDefinitionReader(context).register(MvcOnly::class.java)
        context.registerBean(DispatcherServlet.MULTIPART_RESOLVER_BEAN_NAME, MultipartResolver::class.java, Supplier { resolver })
        context.registerBean(ModPackController::class.java, Supplier {
            ModPackController(
                modpackService, runConfigurationService, taskExecutionService, MaintenanceGate(), admittingScreening()
            )
        })
        context.refresh()
        MockMvcBuilders.webAppContextSetup(context)
            .addFilters<DefaultMockMvcBuilder>(UploadLimitFilter(
                    UploadLimiter(true, 1, store, clock), UploadBans(false, InMemoryBanStore(), clock), true, ObjectMapper()
                ))
            .build()
    }

    @AfterEach
    fun close() {
        context.close()
    }

    private fun acceptEveryUpload() {
        every { runConfigurationService.createRunConfig(any(), any(), any(), any(), any(), any()) } returns
                RunConfiguration().apply { assignEntityId(this, "rc") }
        every { modpackService.saveUploadedFile(any()) } returns ModPack().apply { assignEntityId(this, "mp") }
        justRun { taskExecutionService.submitTaskInQueue(any()) }
    }

    /** An upload as a browser sends it: a multipart body the servlet container has not parsed yet. */
    private fun rawUpload(content: ByteArray = "zipzipzip".toByteArray()): MockHttpServletRequestBuilder =
        MockMvcRequestBuilders.post("/api/v2/modpacks/upload")
            .contentType("multipart/form-data; boundary=spc")
            .param("minecraftVersion", "1.20.1")
            .param("modloader", "Forge")
            .param("modloaderVersion", "47.2.0")
            .param("startArgs", "")
            .param("clientMods", "")
            .param("whiteListMods", "")
            .with { request ->
                request.addPart(MockPart("file", "pack.zip", content))
                request
            }

    @Test
    fun aRefusedUploadNeverReachesTheMultipartResolver() {
        acceptEveryUpload()
        val admitted = mockMvc.perform(rawUpload()).andReturn().response
        assertEquals(200, admitted.status, admitted.contentAsString)
        assertEquals(1, resolver.resolved.get(), "the admitted upload never reached the resolver, so this proves nothing")

        val refused = mockMvc.perform(rawUpload()).andReturn().response

        assertEquals(429, refused.status, refused.contentAsString)
        assertEquals(1, resolver.resolved.get(), "the refused upload was parsed before it was refused")
    }

    @Test
    fun anUploadTheControllerTurnsDownStillUsedUpItsSlot() {
        acceptEveryUpload()
        val invalid = mockMvc.perform(rawUpload(ByteArray(0))).andReturn().response
        assertEquals(400, invalid.status, invalid.contentAsString)

        val next = mockMvc.perform(rawUpload()).andReturn().response

        assertEquals(429, next.status, "a slot used at admission was handed back: ${next.contentAsString}")
    }
}
