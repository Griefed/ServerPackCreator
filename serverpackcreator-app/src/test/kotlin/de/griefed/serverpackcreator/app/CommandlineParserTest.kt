package de.griefed.serverpackcreator.app

import de.griefed.serverpackcreator.api.utilities.common.JarInformation
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.prefs.Preferences

/**
 * Characterization tests pinning the argument-to-mode mapping, the priority ordering and the
 * file/locale parsing of [CommandlineParser] before any app-module restructuring (Phase 2).
 * Only the deterministic branches are pinned — every mode-argument returns before the
 * GraphicsEnvironment.isHeadless()-dependent GUI/failsafe checks, so these tests do not depend
 * on whether the test-JVM has a display.
 */
internal class CommandlineParserTest {
    private val appInfo = JarInformation(CommandlineParserTest::class.java)

    /**
     * Builds a CommandlineParser for the given arguments.
     */
    private fun parse(vararg args: String) = CommandlineParser(arrayOf(*args), appInfo)

    /**
     * Pins that each explicit mode-argument selects its corresponding mode.
     */
    @Test
    fun explicitModeArgumentsSelectTheirMode() {
        Assertions.assertEquals(Mode.HELP, parse("-help").mode)
        Assertions.assertEquals(Mode.UPDATE, parse("-update").mode)
        Assertions.assertEquals(Mode.WITHALLINCONFIGDIR, parse("-withallinconfigdir").mode)
        Assertions.assertEquals(Mode.CLI, parse("-cli").mode)
        Assertions.assertEquals(Mode.WEB, parse("-web").mode)
    }

    /**
     * A flag is a whole argument. A project link or a path that merely *contains* one is a value: the
     * verification workflow passes `-verifyclientside <link>`, and `inventory-helper` contains `-help`.
     */
    @Test
    fun anArgumentThatOnlyContainsAFlagSelectsNothing() {
        for (link in listOf("https://modrinth.com/mod/inventory-helper", "https://www.curseforge.com/minecraft/mc-mods/auto-update")) {
            val parsed = parse("-verifyclientside", link, "--output", "report.md")
            Assertions.assertEquals(Mode.VERIFY_CLIENTSIDE, parsed.mode, link)
            Assertions.assertEquals(link, parsed.clientsideVerifyLink.get())
        }
        Assertions.assertEquals(Mode.CONFIG, parse("-config", "/packs/pack-cgen/server.conf").mode)
    }

    @Test
    fun aFlagMayBeWrittenWithTwoDashes() {
        Assertions.assertEquals(Mode.HELP, parse("--help").mode)
        Assertions.assertEquals(Mode.UPDATE, parse("--update").mode)
    }

    /** One matching rule for every mode: the clientside verbs and `-lang` accept two dashes like the rest. */
    @Test
    fun everyModeFlagAcceptsOneOrTwoDashes(@TempDir tempDir: File) {
        val verify = parse("--verifyclientside", "https://modrinth.com/mod/sodium")
        Assertions.assertEquals(Mode.VERIFY_CLIENTSIDE, verify.mode)
        Assertions.assertEquals("https://modrinth.com/mod/sodium", verify.clientsideVerifyLink.get())

        val report = parse("--clientsidereport", "https://modrinth.com/mod/sodium")
        Assertions.assertEquals(Mode.CLIENTSIDE_REPORT, report.mode)
        Assertions.assertEquals("https://modrinth.com/mod/sodium", report.clientsideLink.get())

        val scan = parse("--scan", tempDir.absolutePath)
        Assertions.assertEquals(Mode.SCAN, scan.mode)
        Assertions.assertEquals(tempDir, scan.scanDirectory.get())

        val apply = parse("--clientsideapply", "--report", "report.json")
        Assertions.assertEquals(Mode.CLIENTSIDE_APPLY, apply.mode)
        Assertions.assertEquals("report.json", apply.clientsideApplyReport.get())

        Assertions.assertEquals("en_us", parse("--lang", "en_us", "-cli").language.toString())
    }

    /** The rule is one or two dashes, not any number: `---help` is not a flag at all. */
    @Test
    fun threeDashesAreNotAFlag() {
        Assertions.assertNotEquals(Mode.HELP, parse("---help").mode)
        Assertions.assertNotEquals(Mode.VERIFY_CLIENTSIDE, parse("---verifyclientside", "link").mode)
    }

    /** `--home` is declared with two dashes, and the shared rule accepts it with one as well. */
    @Test
    fun homeAcceptsOneDash(@TempDir tempDir: File) {
        val previous = HomeDirectoryPreference.stored()
        try {
            Assertions.assertEquals(tempDir.absoluteFile, parse("-home", tempDir.absolutePath, "-cli").homeDir.get())
        } finally {
            previous?.let { HomeDirectoryPreference.store(it) }
        }
    }

    /**
     * Pins the priority ordering: HELP wins over UPDATE, UPDATE wins over CLI, and
     * WITHALLINCONFIGDIR wins over CONFIG, regardless of argument order on the commandline.
     */
    @Test
    fun higherPriorityModesWinRegardlessOfOrder() {
        Assertions.assertEquals(Mode.HELP, parse("-cli", "-update", "-help").mode)
        Assertions.assertEquals(Mode.UPDATE, parse("-web", "-update").mode)
        Assertions.assertEquals(Mode.WITHALLINCONFIGDIR, parse("-config", "config.conf", "-withallinconfigdir").mode)
    }

    /**
     * Pins that -config selects CONFIG mode and captures the config-file it was given, whether or not
     * that file exists.
     *
     * Dropping the non-existent case here would leave the CONFIG dispatch in [ServerPackCreator.run]
     * calling `get()` on an empty Optional — a bare NoSuchElementException instead of a message naming
     * the path the user mistyped. Parsing records what was typed;
     * deciding whether it is usable belongs to the command that runs it.
     */
    @Test
    fun configModeCapturesTheConfigFileItWasGiven(@TempDir tempDir: File) {
        val configFile = File(tempDir, "server pack.conf")
        configFile.writeText("modpackDir = \"x\"")
        val parser = parse("-config", configFile.absolutePath)
        Assertions.assertEquals(Mode.CONFIG, parser.mode)
        Assertions.assertTrue(parser.serverPackConfig.isPresent)
        Assertions.assertEquals(configFile, parser.serverPackConfig.get())

        val missingFile = File(tempDir, "missing.conf")
        val missing = parse("-config", missingFile.absolutePath)
        Assertions.assertEquals(Mode.CONFIG, missing.mode)
        Assertions.assertTrue(
            missing.serverPackConfig.isPresent,
            "the path must survive parsing, so the run can name the file it could not find"
        )
        Assertions.assertEquals(missingFile, missing.serverPackConfig.get())
    }

    /**
     * Pins that a path-taking argument given as the very last word on the commandline is reported as
     * a missing value rather than read past the end of the argument list.
     *
     * An unguarded `argsList[indexOf(flag) + 1]` aborts the whole application with an
     * IndexOutOfBoundsException before it has printed anything a user could act on.
     */
    @Test
    fun pathArgumentsWithoutAValueAreReportedNotThrown() {
        Assertions.assertDoesNotThrow({ parse("-config") }, "-config with no path must not throw")
        Assertions.assertDoesNotThrow({ parse("-cgen") }, "-cgen with no path must not throw")
        Assertions.assertDoesNotThrow({ parse("-feelinglucky") }, "-feelinglucky with no path must not throw")
        Assertions.assertDoesNotThrow({ parse("--setup") }, "--setup with no path must not throw")
        Assertions.assertDoesNotThrow({ parse("-config", "pack.conf", "--destination") }, "--destination with no path must not throw")

        Assertions.assertEquals(Mode.CONFIG, parse("-config").mode)
        Assertions.assertTrue(parse("-config").serverPackConfig.isEmpty, "no path given means nothing to run")
        Assertions.assertTrue(parse("-cgen").modpackDirectory.isEmpty)
        Assertions.assertTrue(parse("-feelinglucky").modpackDirectory.isEmpty)
        Assertions.assertTrue(parse("-config", "pack.conf", "--destination").serverPackDestination.isEmpty)
    }

    /**
     * Pins the same missing-value handling for --home, which is parsed ahead of the mode-dispatch and
     * therefore threw before any mode had even been chosen. The stored preference is saved and
     * restored so the developer machine's real setting is left untouched.
     */
    @Test
    fun homeArgumentWithoutAValueIsReportedNotThrown() {
        val previous = HomeDirectoryPreference.stored()
        try {
            Assertions.assertDoesNotThrow({ parse("--home") }, "--home with no path must not throw")
            Assertions.assertTrue(parse("--home").homeDir.isEmpty)
        } finally {
            previous?.let { HomeDirectoryPreference.store(it) }
        }
    }

    /**
     * Pins that --destination alongside -config captures the destination-directory.
     */
    @Test
    fun configModeWithDestinationCapturesDestination(@TempDir tempDir: File) {
        val configFile = File(tempDir, "pack.conf")
        configFile.writeText("modpackDir = \"x\"")
        val destination = File(tempDir, "out")
        val parser = parse("-config", configFile.absolutePath, "--destination", destination.absolutePath)
        Assertions.assertEquals(Mode.CONFIG, parser.mode)
        Assertions.assertTrue(parser.serverPackDestination.isPresent)
        Assertions.assertEquals(destination, parser.serverPackDestination.get())
    }

    /**
     * Pins that -feelinglucky selects FEELINGLUCKY mode and captures an existing modpack-dir and
     * destination.
     */
    @Test
    fun feelingLuckyCapturesModpackDirAndDestination(@TempDir tempDir: File) {
        val modpackDir = File(tempDir, "modpack")
        modpackDir.mkdirs()
        val destination = File(tempDir, "out")
        val parser = parse("-feelinglucky", modpackDir.absolutePath, "--destination", destination.absolutePath)
        Assertions.assertEquals(Mode.FEELINGLUCKY, parser.mode)
        Assertions.assertEquals(modpackDir, parser.modpackDirectory.get())
        Assertions.assertEquals(destination, parser.serverPackDestination.get())
    }

    /**
     * Pins that -cgen selects CGEN mode and captures an existing modpack-directory.
     */
    @Test
    fun cgenCapturesModpackDirectory(@TempDir tempDir: File) {
        val modpackDir = File(tempDir, "modpack")
        modpackDir.mkdirs()
        val parser = parse("-cgen", modpackDir.absolutePath)
        Assertions.assertEquals(Mode.CGEN, parser.mode)
        Assertions.assertEquals(modpackDir, parser.modpackDirectory.get())
    }

    /**
     * Pins that -scan selects SCAN mode and captures the directory plus the loader/Minecraft options
     * regardless of their order relative to the directory.
     */
    @Test
    fun scanModeCapturesDirectoryLoaderAndMinecraftVersion(@TempDir tempDir: File) {
        val modsDir = File(tempDir, "mods")
        modsDir.mkdirs()
        val parser = parse("-scan", modsDir.absolutePath, "--loader", "Forge", "--minecraft", "1.20.1")
        Assertions.assertEquals(Mode.SCAN, parser.mode)
        Assertions.assertEquals(modsDir, parser.scanDirectory.get())
        Assertions.assertEquals("Forge", parser.scanLoader)
        Assertions.assertEquals("1.20.1", parser.scanMinecraftVersion)
    }

    /**
     * An empty directory argument names no directory. Java 25 reads an empty path as the working directory, so it
     * must not be captured as one.
     */
    @Test
    fun anEmptyScanDirectoryIsNotCaptured() {
        val parser = parse("-scan", "", "--loader", "Forge", "--minecraft", "1.20.1")
        Assertions.assertEquals(Mode.SCAN, parser.mode)
        Assertions.assertTrue(parser.scanDirectory.isEmpty)
    }

    /**
     * Pins that -clientsidereport selects CLIENTSIDE_REPORT mode and captures the project-link.
     */
    @Test
    fun clientsideReportModeCapturesProjectLink() {
        val parser = parse("-clientsidereport", "https://modrinth.com/mod/jei")
        Assertions.assertEquals(Mode.CLIENTSIDE_REPORT, parser.mode)
        Assertions.assertEquals("https://modrinth.com/mod/jei", parser.clientsideLink.get())
    }

    /**
     * Pins that -verifyclientside selects VERIFY_CLIENTSIDE mode with the project-link and output.
     */
    @Test
    fun verifyClientsideModeCapturesLinkAndOutput() {
        val parser = parse("-verifyclientside", "https://modrinth.com/mod/jei", "--output", "report.md")
        Assertions.assertEquals(Mode.VERIFY_CLIENTSIDE, parser.mode)
        Assertions.assertEquals("https://modrinth.com/mod/jei", parser.clientsideVerifyLink.get())
        Assertions.assertEquals("report.md", parser.clientsideVerifyOutput)
    }

    /**
     * Pins that -clientsideapply selects CLIENTSIDE_APPLY mode and captures the report-path from
     * either the --report option or the positional argument.
     */
    @Test
    fun clientsideApplyModeCapturesReportPath() {
        val optionForm = parse("-clientsideapply", "--report", "report.json")
        Assertions.assertEquals(Mode.CLIENTSIDE_APPLY, optionForm.mode)
        Assertions.assertEquals("report.json", optionForm.clientsideApplyReport.get())

        val positionalForm = parse("-clientsideapply", "report.json")
        Assertions.assertEquals("report.json", positionalForm.clientsideApplyReport.get())
    }

    /**
     * Pins that -lang parses the following argument into a locale, and that its absence leaves
     * the language null so the ApiProperties-locale is used downstream.
     */
    @Test
    fun langArgumentParsesLocale() {
        val parser = parse("-lang", "en_us", "-cli")
        Assertions.assertEquals("en_us", parser.language.toString())
        Assertions.assertNull(parse("-cli").language)
    }

    /** A trailing `-lang` has no value to read: it sets no language, and must not abort startup. */
    @Test
    fun langAsTheLastArgumentSetsNoLanguage() {
        val parser = Assertions.assertDoesNotThrow<CommandlineParser> { parse("-cli", "-lang") }
        Assertions.assertNull(parser.language)
    }

    /**
     * Pins the default properties-file selection: overrides.properties next to the JAR wins over
     * serverpackcreator.properties; the test-JVM has neither, so it defaults to the latter.
     */
    @Test
    fun defaultPropertiesFileFallsBackToServerPackCreatorProperties() {
        val parser = parse("-cli")
        Assertions.assertEquals("serverpackcreator.properties", parser.propertiesFile.name)
    }

    /**
     * Pins that --setup with an existing properties-file selects SETUP mode and captures the
     * file as the properties-file to load.
     */
    @Test
    fun setupModeCapturesPropertiesFile(@TempDir tempDir: File) {
        val propertiesFile = File(tempDir, "custom.properties")
        propertiesFile.writeText("de.griefed.serverpackcreator.language=en_GB")
        val parser = parse("--setup", propertiesFile.absolutePath)
        Assertions.assertEquals(Mode.SETUP, parser.mode)
        Assertions.assertEquals(propertiesFile, parser.propertiesFile)
    }

    /**
     * Pins the --home side-effect: a valid home-directory is stored both on the parser and in the `Preferences` node
     * that `-api` will read it back from.
     *
     * Read through `HomeDirectoryPreference` rather than a hard-coded node name, because which node holds the home is
     * resolved (`ApiProperties.resolvePreferencesNode`) — a host claiming its own node, as the grinder and every test
     * JVM do, must see its own value. Asserting against the literal `ServerPackCreator` node would pass only when the
     * default happened to be in play, and would read a stale value otherwise. The preference is saved and restored so
     * the developer machine's real setting is left untouched.
     */
    @Test
    fun homeArgumentStoresHomeDirectoryPreference(@TempDir tempDir: File) {
        val previous = HomeDirectoryPreference.stored()
        try {
            val parser = parse("--home", tempDir.absolutePath, "-cli")
            Assertions.assertEquals(tempDir.absoluteFile, parser.homeDir.get())
            Assertions.assertEquals(
                tempDir.absolutePath,
                HomeDirectoryPreference.stored(),
                "--home must land in the node -api resolves, not in whichever node was hard-coded"
            )
        } finally {
            previous?.let { HomeDirectoryPreference.store(it) }
        }
    }
}
