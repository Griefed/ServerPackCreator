package de.griefed.serverpackcreator.app.web.modpack

import de.griefed.serverpackcreator.app.web.Scroll
import de.griefed.serverpackcreator.app.web.assertListRoute
import de.griefed.serverpackcreator.app.web.assignEntityId
import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceGate
import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceRefusal
import de.griefed.serverpackcreator.app.web.pageOf
import de.griefed.serverpackcreator.app.web.scan.UploadIntake
import de.griefed.serverpackcreator.app.web.serverpack.ServerPack
import de.griefed.serverpackcreator.app.web.serverpack.customizing.RunConfiguration
import de.griefed.serverpackcreator.app.web.serverpack.runconfiguration.RunConfigurationService
import de.griefed.serverpackcreator.app.web.task.TaskExecutionServiceImpl
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.test.web.servlet.result.MockMvcResultMatchers
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.time.Duration
import java.util.*

/**
 * Characterization tests pinning the request-mappings, status-codes and response-shapes of
 * [ModPackController] with mocked services, using a standalone MockMvc — no Spring context,
 * no MongoDB.
 */
internal class ModPackControllerTest {
    private val modpackService: ModPackService = mockk()
    private val runConfigurationService: RunConfigurationService = mockk()
    private val taskExecutionService: TaskExecutionServiceImpl = mockk()
    private val maintenanceGate = MaintenanceGate()
    private val uploadIntake: UploadIntake = mockk()
    private val mockMvc: MockMvc = MockMvcBuilders
        .standaloneSetup(ModPackController(
            modpackService, runConfigurationService, taskExecutionService, maintenanceGate, uploadIntake
        ))
        .build()

    /**
     * Builds a minimal modpack-entity for stubbing service-responses, assigning the
     * normally database-managed ID via reflection.
     */
    private fun modPack(id: String, name: String = "Test Pack"): ModPack {
        val modpack = ModPack()
        assignEntityId(modpack, id)
        modpack.name = name
        return modpack
    }

    /**
     * Builds a minimal run-configuration entity for stubbing service-responses, assigning the
     * normally database-managed ID via reflection.
     */
    private fun runConfig(id: String): RunConfiguration {
        val runConfiguration = RunConfiguration()
        assignEntityId(runConfiguration, id)
        return runConfiguration
    }

    /**
     * Pins that downloading an unknown modpack yields a 404.
     */
    @Test
    fun downloadUnknownModpackIsNotFound() {
        every { modpackService.getModpack("missing") } returns Optional.empty()
        mockMvc.perform(MockMvcRequestBuilders.get("/api/v2/modpacks/download/missing"))
            .andExpect(MockMvcResultMatchers.status().isNotFound)
    }

    /**
     * Pins that a known modpack without a stored archive also yields a 404 on download.
     */
    @Test
    fun downloadModpackWithoutArchiveIsNotFound() {
        val modpack = modPack("known")
        every { modpackService.getModpack("known") } returns Optional.of(modpack)
        every { modpackService.getModPackArchive(modpack) } returns Optional.empty()
        mockMvc.perform(MockMvcRequestBuilders.get("/api/v2/modpacks/download/known"))
            .andExpect(MockMvcResultMatchers.status().isNotFound)
    }

    /**
     * Pins that an upload with an empty file is rejected with a 400 and an ERROR-status response.
     */
    @Test
    fun uploadWithEmptyFileIsBadRequest() {
        val emptyFile = MockMultipartFile("file", "empty.zip", "application/zip", ByteArray(0))
        mockMvc.perform(
            MockMvcRequestBuilders.multipart("/api/v2/modpacks/upload")
                .file(emptyFile)
                .param("minecraftVersion", "1.20.1")
                .param("modloader", "Forge")
                .param("modloaderVersion", "47.2.0")
                .param("startArgs", "")
                .param("clientMods", "")
                .param("whiteListMods", "")
        )
            .andExpect(MockMvcResultMatchers.status().isBadRequest)
            .andExpect(MockMvcResultMatchers.jsonPath("$.success").value(false))
            .andExpect(MockMvcResultMatchers.jsonPath("$.status").value("ERROR"))
    }

    /** A generation request is refused during maintenance, and nothing is queued or created. */
    @Test
    fun aGenerationRequestReachingTheControllerDuringMaintenanceIsRefusedAndQueuesNothing() {
        every { modpackService.getModpack("modpack1") } returns Optional.of(modPack("modpack1"))
        every { runConfigurationService.createRunConfig(any(), any(), any(), any(), any(), any()) } returns runConfig("rc")
        justRun { taskExecutionService.submitTaskInQueue(any()) }

        maintenanceGate.closeFor(Duration.ofSeconds(1)) {
            mockMvc.perform(
                MockMvcRequestBuilders.post("/api/v2/modpacks/generate")
                    .param("modPackID", "modpack1")
                    .param("minecraftVersion", "1.20.1")
                    .param("modloader", "Forge")
                    .param("modloaderVersion", "47.2.0")
                    .param("startArgs", "")
                    .param("clientMods", "")
                    .param("whiteListMods", "")
            )
                .andExpect(MockMvcResultMatchers.status().isServiceUnavailable)
                .andExpect(MockMvcResultMatchers.jsonPath("$.message").value(MaintenanceRefusal.MESSAGE))
            true
        }

        verify(exactly = 0) { runConfigurationService.createRunConfig(any(), any(), any(), any(), any(), any()) }
        verify(exactly = 0) { taskExecutionService.submitTaskInQueue(any()) }
    }

    /**
     * Pins that requesting generation for an unknown modpack is rejected with a 400.
     */
    @Test
    fun generationForUnknownModpackIsBadRequest() {
        every { modpackService.getModpack("missing") } returns Optional.empty()
        mockMvc.perform(
            MockMvcRequestBuilders.post("/api/v2/modpacks/generate")
                .param("modPackID", "missing")
                .param("minecraftVersion", "1.20.1")
                .param("modloader", "Forge")
                .param("modloaderVersion", "47.2.0")
                .param("startArgs", "")
                .param("clientMods", "")
                .param("whiteListMods", "")
        )
            .andExpect(MockMvcResultMatchers.status().isBadRequest)
            .andExpect(MockMvcResultMatchers.jsonPath("$.success").value(false))
    }

    /**
     * Pins that requesting generation with a run-configuration for which a server pack already
     * exists is rejected with a 400 and GENERATED-status.
     */
    @Test
    fun generationForExistingServerPackIsBadRequest() {
        val modpack = modPack("modpack1")
        val existingConfig = runConfig("runconfig1")
        val serverPack = ServerPack(0, existingConfig, null, "test", null, "modpack1")
        assignEntityId(serverPack, "serverpack1")
        modpack.serverPacks.add(serverPack)
        every { modpackService.getModpack("modpack1") } returns Optional.of(modpack)
        every {
            runConfigurationService.createRunConfig("1.20.1", "Forge", "47.2.0", "", "", "")
        } returns existingConfig
        mockMvc.perform(
            MockMvcRequestBuilders.post("/api/v2/modpacks/generate")
                .param("modPackID", "modpack1")
                .param("minecraftVersion", "1.20.1")
                .param("modloader", "Forge")
                .param("modloaderVersion", "47.2.0")
                .param("startArgs", "")
                .param("clientMods", "")
                .param("whiteListMods", "")
        )
            .andExpect(MockMvcResultMatchers.status().isBadRequest)
            .andExpect(MockMvcResultMatchers.jsonPath("$.status").value("GENERATED"))
            .andExpect(MockMvcResultMatchers.jsonPath("$.serverPackId").value("serverpack1"))
    }

    /**
     * A server pack whose run-configuration reference no longer resolves cannot be the one requested, and
     * must not fail the check for a pack that already exists.
     */
    @Test
    fun aServerPackWithoutARunConfigurationDoesNotBreakTheExistingPackCheck() {
        val modpack = modPack("modpack1")
        val existingConfig = runConfig("runconfig1")
        val unresolved = ServerPack(0, null, null, "orphan", null, "modpack1")
        assignEntityId(unresolved, "orphan1")
        val serverPack = ServerPack(0, existingConfig, null, "test", null, "modpack1")
        assignEntityId(serverPack, "serverpack1")
        modpack.serverPacks.add(unresolved)
        modpack.serverPacks.add(serverPack)
        every { modpackService.getModpack("modpack1") } returns Optional.of(modpack)
        every {
            runConfigurationService.createRunConfig("1.20.1", "Forge", "47.2.0", "", "", "")
        } returns existingConfig
        mockMvc.perform(
            MockMvcRequestBuilders.post("/api/v2/modpacks/generate")
                .param("modPackID", "modpack1")
                .param("minecraftVersion", "1.20.1")
                .param("modloader", "Forge")
                .param("modloaderVersion", "47.2.0")
                .param("startArgs", "")
                .param("clientMods", "")
                .param("whiteListMods", "")
        )
            .andExpect(MockMvcResultMatchers.status().isBadRequest)
            .andExpect(MockMvcResultMatchers.jsonPath("$.serverPackId").value("serverpack1"))
    }

    /**
     * Pins the happy generation-path: a new run-configuration queues a generation-task.
     */
    @Test
    fun generationForNewRunConfigurationIsQueued() {
        val modpack = modPack("modpack1")
        every { modpackService.getModpack("modpack1") } returns Optional.of(modpack)
        every {
            runConfigurationService.createRunConfig("1.20.1", "Forge", "47.2.0", "", "", "")
        } returns runConfig("runconfig2")
        justRun { taskExecutionService.submitTaskInQueue(any()) }
        mockMvc.perform(
            MockMvcRequestBuilders.post("/api/v2/modpacks/generate")
                .param("modPackID", "modpack1")
                .param("minecraftVersion", "1.20.1")
                .param("modloader", "Forge")
                .param("modloaderVersion", "47.2.0")
                .param("startArgs", "")
                .param("clientMods", "")
                .param("whiteListMods", "")
        )
            .andExpect(MockMvcResultMatchers.status().isOk)
            .andExpect(MockMvcResultMatchers.jsonPath("$.success").value(true))
            .andExpect(MockMvcResultMatchers.jsonPath("$.status").value("QUEUED"))
    }

    /**
     * Pins that all modpacks are served as a JSON-list and a single modpack by ID returns 200,
     * while an unknown ID returns 404.
     */
    @Test
    fun modpacksAreServedByListAndId() {
        every { modpackService.getModpackPage(any()) } answers { pageOf(firstArg(), 1) { modPack("modpack1") } }
        every { modpackService.getModpack("modpack1") } returns Optional.of(modPack("modpack1"))
        every { modpackService.getModpack("missing") } returns Optional.empty()
        mockMvc.perform(MockMvcRequestBuilders.get("/api/v2/modpacks/all"))
            .andExpect(MockMvcResultMatchers.status().isOk)
            .andExpect(MockMvcResultMatchers.jsonPath("$[0].id").value("modpack1"))
        mockMvc.perform(MockMvcRequestBuilders.get("/api/v2/modpacks/modpack1"))
            .andExpect(MockMvcResultMatchers.status().isOk)
            .andExpect(MockMvcResultMatchers.jsonPath("$.id").value("modpack1"))
        mockMvc.perform(MockMvcRequestBuilders.get("/api/v2/modpacks/missing"))
            .andExpect(MockMvcResultMatchers.status().isNotFound)
    }

    /** Both modpack list routes answer one page at a time, in newest-first order, and never read the collection whole. */
    @Test
    fun everyModpackListRouteIsPaged() {
        val asked = mutableListOf<Scroll>()
        every { modpackService.getModpackPage(capture(asked)) } answers { pageOf(firstArg(), 250) { modPack("modpack$it") } }

        for (path in listOf("/api/v2/modpacks/all", "/api/v2/modpacks/allpaginated")) {
            mockMvc.assertListRoute(path, asked, ModPackService.ORDER)
        }
    }

    /**
     * Pins that a modpack can be retrieved by the ID of one of its server packs.
     */
    @Test
    fun modpackIsServedByServerPackId() {
        every { modpackService.getByServerPack("serverpack1") } returns Optional.of(modPack("modpack1"))
        mockMvc.perform(MockMvcRequestBuilders.get("/api/v2/modpacks/byserverpack/serverpack1"))
            .andExpect(MockMvcResultMatchers.status().isOk)
            .andExpect(MockMvcResultMatchers.jsonPath("$.id").value("modpack1"))
    }

    /**
     * Pins that the upload endpoint refuses a non-multipart body with 415 rather than accepting it.
     *
     * `consumes = MULTIPART_FORM_DATA_VALUE` was added so springdoc would stop documenting this route as
     * taking `application/json`; making Spring enforce the type is the other half of that change and was
     * shipped without a guard.
     */
    @Test
    fun uploadingSomethingThatIsNotMultipartIsRefused() {
        mockMvc.perform(
            MockMvcRequestBuilders.post("/api/v2/modpacks/upload")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"file":"not a multipart body"}""")
        ).andExpect(MockMvcResultMatchers.status().isUnsupportedMediaType)
    }
}
