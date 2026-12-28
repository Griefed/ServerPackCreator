package de.griefed.serverpackcreator.app.updater

import Translations
import com.electronwill.nightconfig.toml.TomlParser
import de.griefed.serverpackcreator.api.ApiProperties
import de.griefed.serverpackcreator.api.PropertyStore
import de.griefed.serverpackcreator.api.settings.ScriptTemplatesConfig
import de.griefed.serverpackcreator.api.settings.WebserviceConfig
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Pins [MigrationManager.migrate]: which migrations a version change selects, and what the migration methods do.
 * ApiProperties is mocked so the previous and current version can be controlled directly. The version-decision
 * cases choose ranges that match no migration method; the cases for a migration method stub exactly what it reads.
 */
internal class MigrationManagerTest {
    private val tomlParser = TomlParser()

    /**
     * Builds a MigrationManager whose mocked ApiProperties reports the given previous- and
     * current-version. setOldVersion is stubbed and returned for verification.
     */
    private fun managerFor(previousVersion: String, currentVersion: String): Pair<MigrationManager, ApiProperties> {
        val apiProperties = mockk<ApiProperties>()
        every { apiProperties.oldVersion() } returns previousVersion
        every { apiProperties.apiVersion } returns currentVersion
        justRun { apiProperties.setOldVersion(any()) }
        return MigrationManager(apiProperties, tomlParser) to apiProperties
    }

    /**
     * Pins the first-run behavior: an empty previous-version stores the current version and runs
     * no migrations.
     */
    @Test
    fun firstRunStoresCurrentVersionWithoutMigrations() {
        val (manager, apiProperties) = managerFor(previousVersion = "", currentVersion = "6.0.0")
        manager.migrate()
        verify(exactly = 1) { apiProperties.setOldVersion("6.0.0") }
        Assertions.assertTrue(manager.migrationMessages.isEmpty())
    }

    /**
     * Pins that running a dev/alpha/beta current-version skips migrations entirely, leaving the
     * stored old-version untouched.
     */
    @Test
    fun devCurrentVersionSkipsMigrations() {
        val (manager, apiProperties) = managerFor(previousVersion = "6.0.0", currentVersion = "dev")
        manager.migrate()
        verify(exactly = 0) { apiProperties.setOldVersion(any()) }
        Assertions.assertTrue(manager.migrationMessages.isEmpty())
    }

    /**
     * Pins that upgrading from a pre-release previous-version skips migrations.
     */
    @Test
    fun upgradeFromPreReleaseSkipsMigrations() {
        val (manager, apiProperties) = managerFor(previousVersion = "6.0.0-beta.1", currentVersion = "6.0.1")
        manager.migrate()
        verify(exactly = 0) { apiProperties.setOldVersion(any()) }
    }

    /**
     * Pins that a non-release current-version (a development branch) skips migrations.
     */
    @Test
    fun nonReleaseCurrentVersionSkipsMigrations() {
        val (manager, apiProperties) = managerFor(previousVersion = "6.0.0", currentVersion = "main")
        manager.migrate()
        verify(exactly = 0) { apiProperties.setOldVersion(any()) }
    }

    /**
     * Pins that a normal release-upgrade with no matching migration-methods still records the
     * new version as the old version for the next run.
     */
    @Test
    fun releaseUpgradeWithoutMatchingMethodsStoresVersion() {
        val (manager, apiProperties) = managerFor(previousVersion = "99.0.0", currentVersion = "99.0.1")
        manager.migrate()
        verify(exactly = 1) { apiProperties.setOldVersion("99.0.1") }
        Assertions.assertTrue(manager.migrationMessages.isEmpty())
    }

    /**
     * Pins that the MigrationMessage value-object formats its from/to versions, change-count and
     * rendered text as the GUI and log expect.
     */
    @Test
    fun migrationMessageRendersChanges() {
        // No MigrationManager needed: MigrationMessage is a nested value-object, not an inner class.
        val message = MigrationManager.MigrationMessage("5.0.0", "6.0.0", mutableListOf("Changed A", "Changed B"))
        Assertions.assertEquals("5.0.0", message.fromVersion())
        Assertions.assertEquals("6.0.0", message.toVersion())
        Assertions.assertEquals(2, message.count())
        Assertions.assertEquals(listOf("Changed A", "Changed B"), message.changes())
        val rendered = message.get()
        Assertions.assertTrue(rendered.contains("From 5.0.0 to 6.0.0"))
        Assertions.assertTrue(rendered.contains("(1): Changed A"))
        Assertions.assertTrue(rendered.contains("(2): Changed B"))
    }

    /**
     * Pins the regex that strips the Kotlin compiler's synthetic lambda suffix off a migration
     * method's name. Both migration discovery and version parsing run every declared method name
     * through it, so a name it fails to clean reaches `toInt()` as e.g. `0lambda` and takes the whole
     * migration run down — or, worse, cleans too much and silently resolves to the wrong version.
     *
     * It had no coverage while being written out twice, in two escaping-heavy copies. Now one
     * constant, pinned here.
     */
    @Test
    fun theLambdaSuffixIsStrippedFromMethodNames() {
        val strip = { name: String -> name.replace(MigrationManager.LAMBDA_SUFFIX, "") }

        // The shapes the compiler actually emits.
        Assertions.assertEquals("SixDotZeroDotZero", strip("SixDotZeroDotZero\$0lambda\$1"))
        Assertions.assertEquals("SixDotZeroDotZero", strip("SixDotZeroDotZero\$lambda\$"))
        Assertions.assertEquals("SixDotZeroDotZero", strip("SixDotZeroDotZero\$12lambda\$34"))

        // A plain migration method must survive untouched.
        Assertions.assertEquals("SixDotZeroDotZero", strip("SixDotZeroDotZero"))
        Assertions.assertEquals("5.0.0", strip("5.0.0"))

        // "lambda" without the dollar-delimiters is part of a name, not a suffix.
        Assertions.assertEquals("lambda", strip("lambda"))
    }

    /**
     * Builds a manager whose mocked ApiProperties exposes a **real** [WebserviceConfig] over a real
     * [PropertyStore], so the 9.0.0 migration's effect on the stored properties is observable.
     */
    private fun managerWithStore(
        previousVersion: String,
        currentVersion: String,
        store: PropertyStore
    ): MigrationManager {
        val apiProperties = mockk<ApiProperties>()
        every { apiProperties.oldVersion() } returns previousVersion
        every { apiProperties.apiVersion } returns currentVersion
        every { apiProperties.webserviceConfig } returns WebserviceConfig(store)
        justRun { apiProperties.setOldVersion(any()) }
        return MigrationManager(apiProperties, tomlParser)
    }

    /**
     * Pins that upgrading to 9.0.0 normalises a database-URI configured under the pre-Spring-Boot-4 key
     * **and tells the operator it happened**.
     *
     * The normalisation alone is already done by `WebserviceConfig.databaseUri` on every read, on every
     * build type. What only a migration can do is *report* it: the rename is invisible otherwise, and an
     * operator whose own tooling, container environment or `overrides.properties` still writes
     * `spring.data.mongodb.uri` needs to know that file is no longer read by Spring.
     */
    @Test
    fun upgradingToNineZeroZeroReportsTheRenamedDatabaseProperty() {
        val store = PropertyStore()
        store.define(WebserviceConfig.LEGACY_DATABASE_URI_KEY, "mongodb://user:pass@dbhost:27017/spcdb")
        val manager = managerWithStore("8.1.1", "9.0.0", store)

        manager.migrate()

        Assertions.assertEquals(
            "mongodb://user:pass@dbhost:27017/spcdb",
            store.properties.getProperty(WebserviceConfig.DATABASE_URI_KEY),
            "The configured URI must be carried over to the key Spring Boot 4 actually reads"
        )
        val reported = manager.migrationMessages.flatMap { it.changes() }
        Assertions.assertTrue(
            reported.any { it.contains(WebserviceConfig.DATABASE_URI_KEY) },
            "The rename must be reported to the operator, naming the new key. Reported: $reported"
        )
    }

    /**
     * Pins that an installation which never configured the old key is left alone — no message, nothing
     * written. A migration that reports itself to everyone is noise, and noise gets ignored.
     */
    @Test
    fun upgradingToNineZeroZeroSaysNothingWhenTheOldKeyWasNeverUsed() {
        val store = PropertyStore()
        store.define(WebserviceConfig.DATABASE_URI_KEY, "mongodb://user:pass@dbhost:27017/spcdb")
        val manager = managerWithStore("8.1.1", "9.0.0", store)

        manager.migrate()

        Assertions.assertTrue(
            manager.migrationMessages.flatMap { it.changes() }.none { it.contains("mongodb") },
            "Nothing to migrate, so nothing should be reported"
        )
    }

    /**
     * An installation last run before 6.0.0, whose home holds [legacyList] under the flat pre-6.0.0 key, with the
     * per-type defaults in `server_files` and every setter the 6.0.0 migration may call recorded.
     */
    private class PreSixInstallation(home: File, legacyList: (File) -> String) {
        val serverFiles = File(home, "server_files").apply { mkdirs() }
        val propertiesFile = File(home, "serverpackcreator.properties")
        val defaults = hashMapOf(
            "sh" to File(serverFiles, "default_template.sh").absolutePath,
            "ps1" to File(serverFiles, "default_template.ps1").absolutePath,
            "bat" to File(serverFiles, "default_template.bat").absolutePath,
            "fish" to File(serverFiles, "default_template.fish").absolutePath
        )
        val applied = slot<HashMap<String, String>>()
        val apiProperties = mockk<ApiProperties>()

        init {
            defaults.values.forEach { File(it).writeText("# a default template\n") }
            propertiesFile.writeText(
                "${ScriptTemplatesConfig.LEGACY_SCRIPT_TEMPLATES_KEY}=${legacyList(serverFiles)}\n"
            )
            every { apiProperties.oldVersion() } returns "5.1.0"
            every { apiProperties.apiVersion } returns "6.0.0"
            justRun { apiProperties.setOldVersion(any()) }
            every { apiProperties.serverPackCreatorPropertiesFile } returns propertiesFile
            every { apiProperties.serverFilesDirectory } returns serverFiles
            every { apiProperties.defaultStartScriptTemplates() } answers { HashMap(defaults) }
            justRun { apiProperties.startScriptTemplates = capture(applied) }
            justRun { apiProperties.saveProperties(any()) }
        }
    }

    /**
     * Pins that upgrading from before 6.0.0 carries the custom templates the flat list named into the per-type
     * templates 6.0.0 reads, keeps the default for every type the list did not name, saves, and reports each one.
     */
    @Test
    fun upgradingToSixZeroZeroCarriesTheLegacyTemplatesIntoThePerTypeTemplates(@TempDir home: File) {
        lateinit var shell: File
        lateinit var powerShell: File
        val installation = PreSixInstallation(home) { serverFiles ->
            shell = File(serverFiles, "custom_template.sh").apply { writeText("#!/usr/bin/env bash\n") }
            powerShell = File(serverFiles, "custom_template.ps1").apply { writeText("Write-Host start\n") }
            "${shell.absolutePath},${powerShell.absolutePath}"
        }
        val manager = MigrationManager(installation.apiProperties, tomlParser)

        manager.migrate()

        Assertions.assertTrue(installation.applied.isCaptured, "The migration never applied the templates it built")
        Assertions.assertEquals(
            installation.defaults + mapOf("sh" to shell.absolutePath, "ps1" to powerShell.absolutePath),
            installation.applied.captured
        )
        verify { installation.apiProperties.saveProperties(installation.propertiesFile) }
        val reported = manager.migrationMessages.flatMap { it.changes() }
        Assertions.assertEquals(2, reported.size, "One change per carried template. Reported: $reported")
        Assertions.assertTrue(reported.any { it.contains(shell.absolutePath) }, "Reported: $reported")
        Assertions.assertTrue(reported.any { it.contains(powerShell.absolutePath) }, "Reported: $reported")
    }

    /**
     * Pins that a list naming only the default templates, as every pre-6.0.0 installation that never customised them
     * stored it, changes nothing, saves nothing and reports nothing. Holds before the fix as well, which discarded
     * everything.
     */
    @Test
    fun upgradingToSixZeroZeroLeavesAListOfDefaultsAlone(@TempDir home: File) {
        val installation = PreSixInstallation(home) { "default_template.ps1,default_template.sh" }
        val manager = MigrationManager(installation.apiProperties, tomlParser)

        manager.migrate()

        Assertions.assertFalse(installation.applied.isCaptured, "Defaults need no per-type setting")
        verify(exactly = 0) { installation.apiProperties.saveProperties(any()) }
        Assertions.assertTrue(manager.migrationMessages.isEmpty())
    }

    /** Pins that a configured per-type template is the newer choice, so the flat list is not carried over it. */
    @Test
    fun upgradingToSixZeroZeroLeavesAConfiguredPerTypeTemplateAlone(@TempDir home: File) {
        val installation = PreSixInstallation(home) { serverFiles ->
            File(serverFiles, "custom_template.sh").apply { writeText("#!/usr/bin/env bash\n") }.absolutePath
        }
        installation.propertiesFile.appendText(
            "${ScriptTemplatesConfig.START_SCRIPT_TEMPLATES_PREFIX}sh=/srv/templates/start.sh\n"
        )
        val manager = MigrationManager(installation.apiProperties, tomlParser)

        manager.migrate()

        Assertions.assertFalse(installation.applied.isCaptured, "The configured per-type template must stay")
        Assertions.assertTrue(manager.migrationMessages.isEmpty())
    }

    /** Pins that a listed template which no longer exists is not carried over, so its type keeps the default. */
    @Test
    fun upgradingToSixZeroZeroKeepsTheDefaultForAListedTemplateThatIsGone(@TempDir home: File) {
        lateinit var shell: File
        val installation = PreSixInstallation(home) { serverFiles ->
            shell = File(serverFiles, "custom_template.sh").apply { writeText("#!/usr/bin/env bash\n") }
            "${shell.absolutePath},${File(serverFiles, "gone_template.ps1").absolutePath}"
        }
        val manager = MigrationManager(installation.apiProperties, tomlParser)

        manager.migrate()

        Assertions.assertEquals(
            installation.defaults + mapOf("sh" to shell.absolutePath),
            installation.applied.captured
        )
        Assertions.assertEquals(1, manager.migrationMessages.flatMap { it.changes() }.size)
    }

    /** A manager upgrading a home whose `log4j2.xml` holds [log4j2Xml] from 9.5.1 to 10.0.0. */
    private fun upgradingToTenZeroZero(home: File, log4j2Xml: String): Pair<MigrationManager, File> {
        val file = File(home, "log4j2.xml").apply { writeText(log4j2Xml) }
        val apiProperties = mockk<ApiProperties>()
        every { apiProperties.oldVersion() } returns "9.5.1"
        every { apiProperties.apiVersion } returns "10.0.0"
        justRun { apiProperties.setOldVersion(any()) }
        every { apiProperties.homeDirectory } returns home
        return MigrationManager(apiProperties, tomlParser) to file
    }

    /** The loggers of a home `log4j2.xml` written before `PluginsLogger` existed. */
    private val log4j2XmlWithoutPluginsLogger = """
        <?xml version="1.0" encoding="UTF-8"?>
        <Configuration monitorInterval="30">
          <Appenders>
            <RollingFile name="AddonsLogger" fileName="logs/addons.log" filePattern="logs/archive/addons.log.%i">
              <PatternLayout pattern="%m%n" />
              <Policies><SizeBasedTriggeringPolicy size="10 MB" /></Policies>
            </RollingFile>
          </Appenders>
          <Loggers>
            <Logger name="AddonsLogger" level="ALL" additivity="false">
              <AppenderRef ref="AddonsLogger" level="INFO" />
            </Logger>
          </Loggers>
        </Configuration>
    """.trimIndent()

    private fun loggerNamed(name: String, log4j2Xml: String): String? =
        Regex("""<Logger\s+name="$name".*?</Logger>""", RegexOption.DOT_MATCHES_ALL).find(log4j2Xml)?.value

    /**
     * Pins that upgrading to 10.0.0 gives a `log4j2.xml` without a `PluginsLogger` one that writes where its
     * `AddonsLogger` writes, keeps the `AddonsLogger` for plugins still asking for it, stays well-formed, and says so.
     */
    @Test
    fun upgradingToTenZeroZeroGivesAnOldLog4jConfigurationThePluginsLogger(@TempDir home: File) {
        val (manager, file) = upgradingToTenZeroZero(home, log4j2XmlWithoutPluginsLogger)

        manager.migrate()

        val migrated = file.readText()
        val pluginsLogger = loggerNamed("PluginsLogger", migrated)
        Assertions.assertNotNull(pluginsLogger, "No PluginsLogger in the migrated file:\n$migrated")
        Assertions.assertTrue(pluginsLogger.orEmpty().contains("""ref="AddonsLogger""""), "Not where AddonsLogger writes")
        Assertions.assertNotNull(loggerNamed("AddonsLogger", migrated), "AddonsLogger must stay")
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val reported = manager.migrationMessages.flatMap { it.changes() }
        Assertions.assertTrue(reported.any { it.contains(file.absolutePath) }, "Reported: $reported")
    }

    /**
     * Pins that a `log4j2.xml` which already declares `PluginsLogger`, or routes no plugin logger the migration could
     * copy, is left byte for byte as it was, and nothing is reported.
     */
    @Test
    fun upgradingToTenZeroZeroLeavesALog4jConfigurationWithItsOwnPluginsLoggerAlone(@TempDir home: File) {
        val current = log4j2XmlWithoutPluginsLogger.replace(
            "  </Loggers>",
            "    <Logger name=\"PluginsLogger\" level=\"ALL\" additivity=\"false\">\n" +
                    "      <AppenderRef ref=\"AddonsLogger\" level=\"INFO\" />\n    </Logger>\n  </Loggers>"
        )
        val custom = log4j2XmlWithoutPluginsLogger.replace("name=\"AddonsLogger\" level", "name=\"MyLogger\" level")
        for (content in listOf(current, custom)) {
            val (manager, file) = upgradingToTenZeroZero(home, content)

            manager.migrate()

            Assertions.assertEquals(content, file.readText())
            Assertions.assertTrue(manager.migrationMessages.isEmpty())
        }
    }

    /**
     * Pins that migrations run in version order. As text, 10.0.0 sorts before 9.0.0, so an upgrade from 8.1.1 to
     * 10.0.0 that needs both must still run 9.0.0's migration first.
     */
    @Test
    fun migrationsRunInVersionOrderAcrossATwoDigitMajor(@TempDir home: File) {
        File(home, "log4j2.xml").writeText(log4j2XmlWithoutPluginsLogger)
        val store = PropertyStore()
        store.define(WebserviceConfig.LEGACY_DATABASE_URI_KEY, "mongodb://dbhost:27017/spcdb")
        val apiProperties = mockk<ApiProperties>()
        every { apiProperties.oldVersion() } returns "8.1.1"
        every { apiProperties.apiVersion } returns "10.0.0"
        justRun { apiProperties.setOldVersion(any()) }
        every { apiProperties.webserviceConfig } returns WebserviceConfig(store)
        every { apiProperties.homeDirectory } returns home
        val manager = MigrationManager(apiProperties, tomlParser)

        manager.migrate()

        val reported = manager.migrationMessages.map { it.changes().joinToString() }
        Assertions.assertEquals(2, reported.size, "Reported: $reported")
        Assertions.assertTrue(reported[0].contains(WebserviceConfig.DATABASE_URI_KEY), "9.0.0 runs first: $reported")
        Assertions.assertTrue(reported[1].contains("log4j2.xml"), "10.0.0 runs second: $reported")
    }

    /** [log4j2Xml] without its comments, so an assertion cannot be satisfied by a commented-out entry. */
    private fun withoutComments(log4j2Xml: String): String =
        log4j2Xml.replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")

    /**
     * Pins that a commented-out `PluginsLogger` is no `PluginsLogger`: the migration still adds one, outside the
     * comment, and leaves the comment as it was.
     */
    @Test
    fun upgradingToTenZeroZeroIgnoresACommentedOutPluginsLogger(@TempDir home: File) {
        val commented = log4j2XmlWithoutPluginsLogger.replace(
            "  </Loggers>",
            "    <!-- <Logger name=\"PluginsLogger\" level=\"ALL\"><AppenderRef ref=\"AddonsLogger\" /></Logger> -->\n  </Loggers>"
        )
        val (manager, file) = upgradingToTenZeroZero(home, commented)

        manager.migrate()

        val migrated = file.readText()
        Assertions.assertNotNull(loggerNamed("PluginsLogger", withoutComments(migrated)), "Migrated:\n$migrated")
        Assertions.assertTrue(migrated.contains("<!-- <Logger name=\"PluginsLogger\""), "The comment must stay")
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
    }

    /**
     * Pins that a commented-out `AddonsLogger` is nothing to copy: a file whose only `AddonsLogger` entry is commented
     * out is left byte for byte as it was, and nothing is reported.
     */
    @Test
    fun upgradingToTenZeroZeroCopiesNoCommentedOutAddonsLogger(@TempDir home: File) {
        val commented = log4j2XmlWithoutPluginsLogger
            .replace("    <Logger name=\"AddonsLogger\"", "    <!-- <Logger name=\"AddonsLogger\"")
            .replace("    </Logger>\n  </Loggers>", "    </Logger> -->\n  </Loggers>")
        Assertions.assertNotEquals(log4j2XmlWithoutPluginsLogger, commented)
        val (manager, file) = upgradingToTenZeroZero(home, commented)

        manager.migrate()

        Assertions.assertEquals(commented, file.readText())
        Assertions.assertTrue(manager.migrationMessages.isEmpty(), "Reported: ${manager.migrationMessages}")
    }

    /** Pins that a self-closing `AddonsLogger` entry is copied as a self-closing `PluginsLogger` one, and reported. */
    @Test
    fun upgradingToTenZeroZeroCopiesASelfClosingAddonsLogger(@TempDir home: File) {
        val selfClosing = log4j2XmlWithoutPluginsLogger.replace(
            Regex("""<Logger name="AddonsLogger".*?</Logger>""", RegexOption.DOT_MATCHES_ALL),
            """<Logger name="AddonsLogger" level="INFO" />"""
        )
        val (manager, file) = upgradingToTenZeroZero(home, selfClosing)

        manager.migrate()

        val migrated = file.readText()
        Assertions.assertTrue(migrated.contains("""<Logger name="PluginsLogger" level="INFO" />"""), "Migrated:\n$migrated")
        Assertions.assertTrue(migrated.contains("""<Logger name="AddonsLogger" level="INFO" />"""), "AddonsLogger must stay")
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        Assertions.assertEquals(1, manager.migrationMessages.size)
    }

    /** Pins that the lines the migration adds to a file with Windows line endings end the same way. */
    @Test
    fun upgradingToTenZeroZeroKeepsWindowsLineEndings(@TempDir home: File) {
        val crlf = log4j2XmlWithoutPluginsLogger.replace("\n", "\r\n")
        val (manager, file) = upgradingToTenZeroZero(home, crlf)

        manager.migrate()

        val migrated = file.readText()
        Assertions.assertNotNull(loggerNamed("PluginsLogger", migrated), "Migrated:\n$migrated")
        Assertions.assertFalse(Regex("(?<!\r)\n").containsMatchIn(migrated), "A line ends in a bare LF:\n$migrated")
    }

    /**
     * Pins that a migration runs when its version is newer than the home's and not newer than the running one, whatever
     * its minor or patch: an upgrade from 3.0.0 to 10.0.0 runs 3.15.0's migration, first, and an upgrade from 3.15.0
     * does not run it again.
     */
    @Test
    fun anUpgradeAcrossMajorsRunsAMigrationWhoseMinorIsAboveTheRunningVersions(@TempDir home: File) {
        for ((previousVersion, expectsThreeFifteen) in listOf("3.0.0" to true, "3.15.0" to false)) {
            val log4j2Xml = File(home, "log4j2.xml").apply { writeText("<Configuration status=\"WARN\">\n</Configuration>\n") }
            val apiProperties = mockk<ApiProperties>()
            every { apiProperties.oldVersion() } returns previousVersion
            every { apiProperties.apiVersion } returns "10.0.0"
            justRun { apiProperties.setOldVersion(any()) }
            every { apiProperties.homeDirectory } returns home
            every { apiProperties.logsDirectory } returns File(home, "logs")
            every { apiProperties.language } returns Locale.UK
            every { apiProperties.serverPackCreatorPropertiesFile } returns File(home, "serverpackcreator.properties")
            every { apiProperties.webserviceConfig } returns WebserviceConfig(PropertyStore())
            val manager = MigrationManager(apiProperties, tomlParser)

            manager.migrate()

            val interval = Translations.migrationmanager_migration_threepointonefilepointzero_interval.toString()
            val reported = manager.migrationMessages.map { it.changes() }
            Assertions.assertEquals(
                expectsThreeFifteen, reported.firstOrNull()?.contains(interval) == true,
                "From $previousVersion, reported: $reported"
            )
            Assertions.assertEquals(expectsThreeFifteen, log4j2Xml.readText().contains("monitorInterval=\"30\""))
        }
    }

    // --- 10.0.0: a home's log4j2.xml rolls by size and deletes by age --------------------------------------------------

    private fun shippedFixture(name: String): String =
        checkNotNull(javaClass.getResource("/migration/log4j2/$name")) { "no fixture $name" }.readText()

    private fun changesReported(manager: MigrationManager): List<String> = manager.migrationMessages.flatMap { it.changes() }

    /**
     * Pins that upgrading to 10.0.0 moves the 9.1.0 home file's two appenders to rolling at 50 MB and deleting archives
     * older than 30 days, keeps the file well-formed, and says so, naming the file and the appenders.
     */
    @Test
    fun upgradingToTenZeroZeroMovesTheLogsToRollingBySizeAndAgeAndSaysSo(@TempDir home: File) {
        val (manager, file) = upgradingToTenZeroZero(home, shippedFixture("log4j2-9.1.0.xml"))

        manager.migrate()

        val migrated = file.readText()
        Assertions.assertEquals(2, Regex("""<SizeBasedTriggeringPolicy size="50 MB" />""").findAll(migrated).count(), migrated)
        Assertions.assertEquals(2, Regex("""<IfLastModified age="30d" />""").findAll(migrated).count(), migrated)
        Assertions.assertFalse(migrated.contains("""max="5""""), "a count-based strategy is left:\n$migrated")
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val reported = changesReported(manager)
        Assertions.assertTrue(
            reported.any { it.contains(file.absolutePath) && it.contains("ApplicationLogger, PluginsLogger") && it.contains("30") },
            "Reported: $reported"
        )
    }

    /** Pins that a home without a `log4j2.xml` is left without one, and nothing is reported. */
    @Test
    fun upgradingToTenZeroZeroWithoutALog4jConfigurationChangesNothing(@TempDir home: File) {
        val (manager, file) = upgradingToTenZeroZero(home, "")
        file.delete()

        manager.migrate()

        Assertions.assertFalse(file.exists(), "a log4j2.xml was created")
        Assertions.assertEquals(emptyList<String>(), changesReported(manager))
    }

    /** Pins that the migration, met again by a file it already moved, changes nothing and reports nothing. */
    @Test
    fun upgradingToTenZeroZeroAgainChangesNothing(@TempDir home: File) {
        val (first, file) = upgradingToTenZeroZero(home, shippedFixture("log4j2-9.1.0.xml"))
        first.migrate()
        val once = file.readText()

        val (again, _) = upgradingToTenZeroZero(home, once)
        again.migrate()

        Assertions.assertEquals(once, file.readText())
        Assertions.assertEquals(emptyList<String>(), changesReported(again))
    }

    /** Pins that a home file that is no well-formed XML is left byte for byte, and that is reported. */
    @Test
    fun upgradingToTenZeroZeroLeavesAnUnreadableLog4jConfigurationAsItIsAndSaysSo(@TempDir home: File) {
        val broken = shippedFixture("log4j2-9.1.0.xml").substringBefore("</Appenders>")
        val (manager, file) = upgradingToTenZeroZero(home, broken)

        manager.migrate()

        Assertions.assertEquals(broken, file.readText())
        val reported = changesReported(manager)
        Assertions.assertTrue(reported.any { it.contains(file.absolutePath) && it.contains("XML") }, "Reported: $reported")
    }

    /** Pins that an appender whose rolling was changed by hand keeps it, the other moves, and the kept one is named. */
    @Test
    fun upgradingToTenZeroZeroNamesARollingChangedByHand(@TempDir home: File) {
        val customised = shippedFixture("log4j2-9.1.0.xml")
            .replaceFirst("""<DefaultRolloverStrategy max="5" />""", """<DefaultRolloverStrategy max="10" />""")
        val (manager, file) = upgradingToTenZeroZero(home, customised)

        manager.migrate()

        Assertions.assertTrue(file.readText().contains("""<DefaultRolloverStrategy max="10" />"""))
        val reported = changesReported(manager)
        Assertions.assertTrue(reported.any { it.contains("PluginsLogger") && it.contains("30") }, "Reported: $reported")
        Assertions.assertTrue(
            reported.any { it.contains("ApplicationLogger") && it.contains("HELP.md") }, "Reported: $reported"
        )
    }

    /**
     * Pins that a file needing both 10.0.0 changes, 6.0.0's with its plugin logger still named `AddonsLogger` as homes
     * written before `PluginsLogger` existed have it, gets both, written once and reported in one message.
     */
    @Test
    fun upgradingToTenZeroZeroMakesBothChangesInOneMessage(@TempDir home: File) {
        val beforePluginsLogger = shippedFixture("log4j2-6.0.0.xml")
            .replace("""<Logger name="PluginsLogger" level""", """<Logger name="AddonsLogger" level""")
        val (manager, file) = upgradingToTenZeroZero(home, beforePluginsLogger)

        manager.migrate()

        val migrated = file.readText()
        Assertions.assertNotNull(loggerNamed("PluginsLogger", withoutComments(migrated)), "Migrated:\n$migrated")
        Assertions.assertEquals(2, Regex("""<IfLastModified age="30d" />""").findAll(migrated).count(), migrated)
        Assertions.assertEquals(1, manager.migrationMessages.size)
        Assertions.assertEquals(2, changesReported(manager).size, "Reported: ${changesReported(manager)}")
    }

    /**
     * Pins that a failure of the rolling step leaves the rest of the 10.0.0 migration standing: the `PluginsLogger` entry
     * is still written, the rolling is left as it is, and both outcomes are reported.
     */
    @Test
    fun upgradingToTenZeroZeroKeepsThePluginsLoggerWhenMovingTheRollingFails(@TempDir home: File) {
        assertARollingStepThatFailsLeavesThePluginsLogger(home) { throw IllegalStateException("the rolling step broke") }
    }

    /** A stack overflow, which a pathological file can drive regular expressions into, is handled the same way. */
    @Test
    fun upgradingToTenZeroZeroKeepsThePluginsLoggerWhenTheRollingStepOverflows(@TempDir home: File) {
        assertARollingStepThatFailsLeavesThePluginsLogger(home) { throw StackOverflowError() }
    }

    /** Runs the 10.0.0 migration in [home] on the 6.0.0 file, its plugin logger still `AddonsLogger`, with [rollingStep]. */
    private fun assertARollingStepThatFailsLeavesThePluginsLogger(home: File, rollingStep: (String) -> LogRollingMigration.Outcome) {
        val beforePluginsLogger = shippedFixture("log4j2-6.0.0.xml")
            .replace("""<Logger name="PluginsLogger" level""", """<Logger name="AddonsLogger" level""")
        val file = File(home, "log4j2.xml").apply { writeText(beforePluginsLogger) }
        val apiProperties = mockk<ApiProperties>()
        every { apiProperties.oldVersion() } returns "9.5.1"
        every { apiProperties.apiVersion } returns "10.0.0"
        justRun { apiProperties.setOldVersion(any()) }
        every { apiProperties.homeDirectory } returns home
        val manager = MigrationManager(apiProperties, tomlParser, rollingStep)

        manager.migrate()

        val migrated = file.readText()
        Assertions.assertNotNull(loggerNamed("PluginsLogger", withoutComments(migrated)), "Migrated:\n$migrated")
        Assertions.assertTrue(migrated.contains("""filePattern="${'$'}{archive}/serverpackcreator.log.%i""""), "the rolling changed")
        val reported = changesReported(manager)
        Assertions.assertEquals(2, reported.size, "Reported: $reported")
        Assertions.assertTrue(reported.any { it.contains(file.absolutePath) && it.contains("could not be moved") }, "Reported: $reported")
    }
}
