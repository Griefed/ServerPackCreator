package de.griefed.serverpackcreator.app.web

import de.griefed.serverpackcreator.api.config.ExclusionFilter
import de.griefed.serverpackcreator.api.config.ModpackSource
import de.griefed.serverpackcreator.app.web.modpack.ModPack
import de.griefed.serverpackcreator.app.web.modpack.ModPackDownload
import de.griefed.serverpackcreator.app.web.modpack.ModPackStatus
import de.griefed.serverpackcreator.app.web.modpack.UploadProgress
import de.griefed.serverpackcreator.app.web.modpack.UploadRejection
import de.griefed.serverpackcreator.app.web.modpack.UploadState
import de.griefed.serverpackcreator.app.web.modpack.ZipResponse
import de.griefed.serverpackcreator.app.web.serverpack.ServerPack
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackDownload
import de.griefed.serverpackcreator.app.web.serverpack.customizing.RunConfiguration
import de.griefed.serverpackcreator.app.web.stats.creation.AmountPerDate
import de.griefed.serverpackcreator.app.web.stats.disk.DiskStatsData
import de.griefed.serverpackcreator.app.web.stats.packs.AmountStatsData
import de.griefed.serverpackcreator.app.web.task.ErrorEntry
import de.griefed.serverpackcreator.app.web.task.QueueEvent
import de.griefed.serverpackcreator.app.web.upload.UploadAllowance
import de.griefed.serverpackcreator.app.web.versions.VersionMetaResponse
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import tools.jackson.databind.json.JsonMapper
import java.util.Date

/**
 * Pins the JSON each web response serialises to through Boot's own Jackson 3 mapper, the one the MVC converter writes
 * every controller's answer with. These shapes are what the SPA and any other client read, so a change to the mapper,
 * a module joining the classpath included, shows up here as the field that moved.
 *
 * Each expected document is `src/test/resources/response-shapes/<name>.json`, compared as a JSON tree, so neither
 * field order nor formatting matters. Every sample fills each field with a distinct value, dates included.
 */
internal class ResponseShapesTest {
    private val mapper: JsonMapper = bootsJsonMapper()

    private val created = Date(1_700_000_000_000L)

    private fun bootsJsonMapper(): JsonMapper {
        var built: JsonMapper? = null
        ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration::class.java))
            .run { context -> built = context.getBean(JsonMapper::class.java) }
        return requireNotNull(built) { "Boot's Jackson auto-configuration provided no JsonMapper" }
    }

    private fun assertShape(name: String, response: Any) {
        val actual = mapper.writerWithDefaultPrettyPrinter().writeValueAsString(response)
        val expected = javaClass.getResource("/response-shapes/$name.json")?.readText()
        Assertions.assertNotNull(expected, "No response-shapes/$name.json. $name serialises to:\n$actual")
        Assertions.assertEquals(mapper.readTree(expected), mapper.readTree(actual), "$name serialises to:\n$actual")
    }

    private fun setField(entity: Any, name: String, value: Any) {
        val field = entity.javaClass.getDeclaredField(name)
        field.isAccessible = true
        field.set(entity, value)
    }

    private fun runConfiguration() = RunConfiguration().apply {
        minecraftVersion = "1.20.1"
        modloader = "Forge"
        modloaderVersion = "47.2.0"
        startArgs = mutableListOf("-Xmx4G")
        clientMods = mutableListOf("oculus-")
        whitelistedMods = mutableListOf("lazydfu-")
    }.also { assignEntityId(it, "rc1") }

    private fun serverPack() = ServerPack(2048, runConfiguration(), "file-sp", "Pack_server_pack.zip", "beef", "mp1")
        .apply {
            downloads = 7
            confirmedWorking = 2
            dateCreated = created
        }.also { assignEntityId(it, "sp1") }

    private fun modPack() = ModPack().apply {
        projectID = "123"
        versionID = "456"
        dateCreated = created
        name = "Pack"
        size = 4096
        downloads = 3
        status = ModPackStatus.QUEUED
        source = ModpackSource.CURSEFORGE
        fileID = "file-mp"
        sha256 = "cafe"
        serverPacks = mutableListOf(serverPack())
    }.also { assignEntityId(it, "mp1") }

    @Test
    fun modPack_() = assertShape("ModPack", modPack())

    @Test
    fun serverPack_() = assertShape("ServerPack", serverPack())

    @Test
    fun runConfiguration_() = assertShape("RunConfiguration", runConfiguration())

    @Test
    fun queueEvent() = assertShape("QueueEvent", QueueEvent().apply {
        modPackId = "mp1"
        serverPackId = "sp1"
        status = ModPackStatus.QUEUED
        message = "Queued"
        timestamp = created
        errors = mutableListOf(ErrorEntry("boom"))
    }.also { assignEntityId(it, "ev1") })

    @Test
    fun modPackDownload() = assertShape("ModPackDownload", ModPackDownload(modPack()).also {
        assignEntityId(it, "mpd1")
        setField(it, "downloadedAt", created)
    })

    @Test
    fun serverPackDownload() = assertShape("ServerPackDownload", ServerPackDownload(serverPack()).also {
        assignEntityId(it, "spd1")
        setField(it, "downloadedAt", created)
    })

    @Test
    fun amountPerDate() = assertShape("AmountPerDate", AmountPerDate(3, "2026-12-13"))

    @Test
    fun diskStatsData() = assertShape("DiskStatsData", DiskStatsData("disk", "modpacks", "/", 1000, 400, 50))

    @Test
    fun amountStatsData() = assertShape(
        "AmountStatsData",
        AmountStatsData(2, 3, 1, hashMapOf("1.20.1" to 2), hashMapOf("Forge" to 2), hashMapOf("47.2.0" to 2))
    )

    @Test
    fun uploadAllowance() = assertShape(
        "UploadAllowance",
        UploadAllowance(true, 5, 2, "2026-12-13T13:00:00Z", 60, true, "2026-12-14T12:00:00Z", false)
    )

    @Test
    fun versionMetaResponse() = assertShape(
        "VersionMetaResponse",
        VersionMetaResponse(
            listOf("1.20.1"), listOf("0.15.11"), listOf("0.15.7"), listOf("0.26.0"),
            mapOf("1.20.1" to listOf("47.2.0")), mapOf("1.21" to listOf("21.0.143"))
        )
    )

    @Test
    fun zipResponse() = assertShape(
        "ZipResponse",
        ZipResponse(
            "Refused", false, "mp1", "rc1", "sp1", ModPackStatus.QUEUED, UploadRejection.BLACKLISTED, 60,
            "2026-12-14T12:00:00Z"
        )
    )

    /** The refusal fields are left out entirely when they hold nothing. */
    @Test
    fun zipResponseWithoutARefusal() = assertShape(
        "ZipResponseWithoutARefusal",
        ZipResponse("Queued", true, "mp1", "rc1", null, ModPackStatus.QUEUED)
    )

    @Test
    fun uploadProgress() = assertShape(
        "UploadProgress",
        UploadProgress(
            "0b5c3a1e-0000-4000-8000-000000000000", UploadState.STORED,
            ZipResponse("Stored.", true, "mp1", "rc1", null, ModPackStatus.QUEUED)
        )
    )

    /** A scanning upload has no answer yet, and says so with an explicit `null`. */
    @Test
    fun uploadProgressWhileScanning() = assertShape(
        "UploadProgressWhileScanning",
        UploadProgress("0b5c3a1e-0000-4000-8000-000000000000", UploadState.SCANNING, null)
    )

    @Test
    fun settings() = assertShape(
        "Settings",
        SettingsController.Settings(
            clientsideMods = listOf("oculus-"),
            whitelistMods = listOf("lazydfu-"),
            supportedModloaders = listOf("Forge", "Fabric"),
            version = "10.0.0",
            devBuild = false,
            directoriesToInclude = listOf("mods"),
            directoriesToExclude = listOf("logs"),
            zipArchiveExclusions = listOf("minecraft_server.jar"),
            exclusionFilter = ExclusionFilter.START,
            isZipFileExclusionEnabled = true,
            isAutoExcludingModsEnabled = false,
            isMinecraftPreReleasesAvailabilityEnabled = true,
            aikarsFlags = "-XX:+UseG1GC",
            language = "en_GB",
            resetEnabled = true,
            nextReset = "2026-12-14T00:00:00Z",
            serverTime = "2026-12-13T12:00:00Z"
        )
    )
}
