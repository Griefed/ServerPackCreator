package de.griefed.serverpackcreator.app.web

import de.griefed.serverpackcreator.api.ApiWrapper
import de.griefed.serverpackcreator.app.web.reset.ResetTimer
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.test.web.servlet.result.MockMvcResultMatchers
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Characterization tests pinning the response-shape of [SettingsController] using the real
 * [de.griefed.serverpackcreator.api.ApiProperties] from the API-module test resources via a
 * standalone MockMvc — no Spring context required.
 */
internal class SettingsControllerTest {
    private val apiWrapper = ApiWrapper.api(
        File(
            File("").absoluteFile.parent,
            "serverpackcreator-api/build/resources/test/serverpackcreator.properties"
        )
    )
    /** The server's clock, fixed the day before Europe/Berlin's clocks go forward. */
    private val serverClock = Clock.fixed(Instant.parse("2027-03-27T12:00:00Z"), ZoneOffset.UTC)

    private fun controller(resetEnabled: Boolean) = SettingsController(
        apiWrapper.apiProperties, ResetTimer(resetEnabled, "0 0 0 * * *", ZoneId.of("Europe/Berlin"), serverClock)
    )

    private val mockMvc: MockMvc = MockMvcBuilders.standaloneSetup(controller(resetEnabled = true)).build()

    /**
     * Pins that the current-settings endpoint serves every settings-field the frontend relies on.
     */
    @Test
    fun currentSettingsListAllConfigurationFields() {
        mockMvc.perform(MockMvcRequestBuilders.get("/api/v2/settings/current"))
            .andExpect(MockMvcResultMatchers.status().isOk)
            .andExpect(MockMvcResultMatchers.jsonPath("$.clientsideMods").isArray)
            .andExpect(MockMvcResultMatchers.jsonPath("$.whitelistMods").isArray)
            .andExpect(MockMvcResultMatchers.jsonPath("$.supportedModloaders").isArray)
            .andExpect(MockMvcResultMatchers.jsonPath("$.version").isString)
            .andExpect(MockMvcResultMatchers.jsonPath("$.devBuild").isBoolean)
            .andExpect(MockMvcResultMatchers.jsonPath("$.directoriesToInclude").isArray)
            .andExpect(MockMvcResultMatchers.jsonPath("$.directoriesToExclude").isArray)
            .andExpect(MockMvcResultMatchers.jsonPath("$.zipArchiveExclusions").isArray)
            // The "is"-prefixed names are the frontend-contract (see setting-store.js); the
            // JsonProperty-annotations in SettingsController keep Jackson from stripping them.
            .andExpect(MockMvcResultMatchers.jsonPath("$.isZipFileExclusionEnabled").isBoolean)
            .andExpect(MockMvcResultMatchers.jsonPath("$.isAutoExcludingModsEnabled").isBoolean)
            .andExpect(MockMvcResultMatchers.jsonPath("$.isMinecraftPreReleasesAvailabilityEnabled").isBoolean)
            .andExpect(MockMvcResultMatchers.jsonPath("$.aikarsFlags").isString)
            .andExpect(MockMvcResultMatchers.jsonPath("$.language").isString)
    }

    /**
     * Pins that all five supported modloaders are reported by the settings endpoint.
     */
    @Test
    fun currentSettingsListAllSupportedModloaders() {
        mockMvc.perform(MockMvcRequestBuilders.get("/api/v2/settings/current"))
            .andExpect(MockMvcResultMatchers.status().isOk)
            .andExpect(
                MockMvcResultMatchers.jsonPath(
                    "$.supportedModloaders",
                    org.hamcrest.Matchers.containsInAnyOrder("Forge", "Fabric", "Quilt", "LegacyFabric", "NeoForge")
                )
            )
    }

    /** The countdown's three inputs: whether the reset is on, when it runs next, and the server's own time. */
    @Test
    fun currentSettingsCarryTheNextResetAndTheServersTime() {
        mockMvc.perform(MockMvcRequestBuilders.get("/api/v2/settings/current"))
            .andExpect(MockMvcResultMatchers.status().isOk)
            .andExpect(MockMvcResultMatchers.jsonPath("$.resetEnabled").value(true))
            .andExpect(MockMvcResultMatchers.jsonPath("$.nextReset").value("2027-03-27T23:00:00Z"))
            .andExpect(MockMvcResultMatchers.jsonPath("$.serverTime").value("2027-03-27T12:00:00Z"))
    }

    /** A disabled reset still reports the server's time, but no next reset, so the SPA shows no countdown. */
    @Test
    fun aDisabledResetIsReportedWithoutANextReset() {
        MockMvcBuilders.standaloneSetup(controller(resetEnabled = false)).build()
            .perform(MockMvcRequestBuilders.get("/api/v2/settings/current"))
            .andExpect(MockMvcResultMatchers.status().isOk)
            .andExpect(MockMvcResultMatchers.jsonPath("$.resetEnabled").value(false))
            .andExpect(MockMvcResultMatchers.jsonPath("$.nextReset", org.hamcrest.Matchers.nullValue()))
            .andExpect(MockMvcResultMatchers.jsonPath("$.serverTime").value("2027-03-27T12:00:00Z"))
    }
}
