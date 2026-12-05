package de.griefed.serverpackcreator.api.settings

import de.griefed.serverpackcreator.api.PropertyStore
import de.griefed.serverpackcreator.api.utilities.common.JarInformation
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.prefs.Preferences

/**
 * Tests for [PathsConfig], the home-directory and derived-paths settings-group. Uses a scratch
 * Preferences-node so the developer-machine's real ServerPackCreator-preferences stay untouched. Pins
 * home-directory resolution, the derived-directory layout, the server-packs override, and the Tomcat-directory
 * quirks.
 */
internal class PathsConfigTest {
    private val scratchPreferences = Preferences.userRoot().node("ServerPackCreatorPathsConfigTest")

    /**
     * Builds a PathsConfig against a fresh store and the scratch Preferences-node. The
     * JarInformation of the test-class resolves to a directory, putting the config in
     * dev-environment-mode.
     */
    private fun pathsConfig(
        store: PropertyStore = PropertyStore(),
        workingDirectory: File = File("").absoluteFile
    ): PathsConfig =
        PathsConfig(
            store,
            scratchPreferences,
            JarInformation(PathsConfigTest::class.java),
            devBuild = true,
            workingDirectory = workingDirectory
        )

    /** Saved so [restoreHomeDirectoryProperty] can put the build's value back. */
    private var homeDirectoryProperty: String? = null

    /**
     * Detaches from the build's scratch-home `-D`. The build sets `de.griefed.serverpackcreator.home` for every test
     * JVM (so a suite cannot write into the source tree), but *this* class exists to exercise the other resolution
     * layers — stored preference, properties-file, dev-environment fallback — none of which are reachable while an
     * explicit override outranks them. Tests that want the override set it themselves.
     */
    @BeforeEach
    fun detachFromTheBuildsScratchHome() {
        homeDirectoryProperty = System.getProperty(PathsConfig.HOME_DIRECTORY_KEY)
        System.clearProperty(PathsConfig.HOME_DIRECTORY_KEY)
    }

    /**
     * Wipes the scratch Preferences-node so each test starts without a stored home-directory, and restores the
     * build's home `-D` so later test classes in this JVM are unaffected.
     */
    @AfterEach
    fun clearScratchPreferences() {
        scratchPreferences.clear()
        scratchPreferences.sync()
        restoreHomeDirectoryProperty()
    }

    /** Puts the build's home `-D` back, or removes ours when the build had not set one. */
    private fun restoreHomeDirectoryProperty() {
        homeDirectoryProperty
            ?.let { System.setProperty(PathsConfig.HOME_DIRECTORY_KEY, it) }
            ?: System.clearProperty(PathsConfig.HOME_DIRECTORY_KEY)
    }

    /**
     * Pins that the shipped-template paths follow a home-directory that changes **after** construction.
     *
     * `homeDirectory` is re-read on every access and `serverFilesDirectory` re-derives from it, so a home change at
     * runtime — `--home`, the `-D` override, or the GUI's settings panel — moves everything SPC reads and writes.
     * The template paths must move with it. They are handed out by `defaultStartScriptTemplates()` /
     * `defaultJavaScriptTemplates()`, so a stale one means generation reads a template out of a directory the user
     * has left behind: their edits appear to do nothing, and nothing reports an error.
     *
     * The existing `defaultScriptTemplatesResideInServerFilesDirectory` cannot catch this — it builds the config
     * *after* setting the home, so a value captured once at construction still looks correct. This one changes the
     * home underneath a live instance, which is the case that matters.
     */
    @Test
    fun defaultTemplatePathsFollowAHomeDirectoryChangedAfterConstruction(@TempDir tempDir: File) {
        val firstHome = File(tempDir, "first-home").apply { mkdirs() }
        val secondHome = File(tempDir, "second-home").apply { mkdirs() }
        scratchPreferences.put(PathsConfig.HOME_DIRECTORY_KEY, firstHome.absolutePath)
        val config = pathsConfig()

        // Reading them first is the point: it is what lets a captured-once value go stale.
        Assertions.assertEquals(firstHome.canonicalFile, config.serverFilesDirectory.parentFile.canonicalFile)
        val before = templatePaths(config)
        for ((name, path) in before) {
            Assertions.assertTrue(
                path.canonicalPath.startsWith(firstHome.canonicalPath),
                "$name should start under the first home, was $path"
            )
        }

        scratchPreferences.put(PathsConfig.HOME_DIRECTORY_KEY, secondHome.absolutePath)

        Assertions.assertEquals(
            secondHome.canonicalFile,
            config.serverFilesDirectory.parentFile.canonicalFile,
            "precondition: serverFilesDirectory itself must follow the new home"
        )
        for ((name, path) in templatePaths(config)) {
            Assertions.assertTrue(
                path.canonicalPath.startsWith(secondHome.canonicalPath),
                "$name still points into the old home ($path) after it changed — generation would read a template " +
                    "from a directory the user has left, so their edits silently do nothing"
            )
        }
    }

    /**
     * The eight template paths, by property name, for asserting on all of them at once.
     *
     * `defaultJavaBatchScriptTemplate` is deprecated and has no resource behind it, but it is still
     * exported, so where it *points* is still worth pinning: an embedder reading it must get a path
     * inside the current home, not one inside a home the user has left.
     */
    @Suppress("DEPRECATION")
    private fun templatePaths(config: PathsConfig): Map<String, File> = mapOf(
        "defaultShellScriptTemplate" to config.defaultShellScriptTemplate,
        "defaultFishScriptTemplate" to config.defaultFishScriptTemplate,
        "defaultPowerShellScriptTemplate" to config.defaultPowerShellScriptTemplate,
        "defaultBatchScriptTemplate" to config.defaultBatchScriptTemplate,
        "defaultJavaShellScriptTemplate" to config.defaultJavaShellScriptTemplate,
        "defaultJavaFishScriptTemplate" to config.defaultJavaFishScriptTemplate,
        "defaultJavaPowerShellScriptTemplate" to config.defaultJavaPowerShellScriptTemplate,
        "defaultJavaBatchScriptTemplate" to config.defaultJavaBatchScriptTemplate
    )

    /**
     * Pins that in a dev-environment without stored preference the home-directory resolves to
     * the current working-directory and is persisted as preference.
     */
    @Test
    fun homeDirectoryResolvesToWorkingDirectoryInDevEnvironment() {
        scratchPreferences.clear()
        val paths = pathsConfig()
        Assertions.assertEquals(File("").absoluteFile, paths.homeDirectory)
        Assertions.assertEquals(
            File("").absolutePath,
            scratchPreferences.get(PathsConfig.HOME_DIRECTORY_KEY, null)
        )
    }

    /**
     * Pins that a stored home-directory preference wins over the dev-environment resolution and
     * that the setter persists a new home-directory.
     */
    @Test
    fun homeDirectoryPrefersAndStoresPreference(@TempDir tempDir: File) {
        val firstHome = File(tempDir, "firstHome")
        firstHome.mkdirs()
        scratchPreferences.put(PathsConfig.HOME_DIRECTORY_KEY, firstHome.absolutePath)
        val paths = pathsConfig()
        Assertions.assertEquals(firstHome.absoluteFile, paths.homeDirectory)

        val secondHome = File(tempDir, "secondHome")
        secondHome.mkdirs()
        paths.homeDirectory = secondHome
        Assertions.assertEquals(secondHome.absoluteFile, paths.homeDirectory)
        Assertions.assertEquals(
            secondHome.absolutePath,
            scratchPreferences.get(PathsConfig.HOME_DIRECTORY_KEY, null)
        )
    }

    /**
     * Pins the derived directory-layout below the home-directory.
     */
    @Test
    fun derivedDirectoriesFollowHomeDirectory(@TempDir tempDir: File) {
        scratchPreferences.put(PathsConfig.HOME_DIRECTORY_KEY, tempDir.absolutePath)
        val paths = pathsConfig()
        val home = tempDir.absoluteFile
        Assertions.assertEquals(File(home, "serverpackcreator.properties"), paths.serverPackCreatorPropertiesFile)
        Assertions.assertEquals(File(home, "overrides.properties"), paths.overridesPropertiesFile)
        Assertions.assertEquals(File(home, "serverpackcreator.conf"), paths.defaultConfig)
        Assertions.assertEquals(File(home, "configs"), paths.configsDirectory)
        Assertions.assertEquals(File(home, "logs"), paths.logsDirectory)
        Assertions.assertEquals(File(home, "manifests"), paths.manifestsDirectory)
        Assertions.assertEquals(File(home, "work"), paths.workDirectory)
        Assertions.assertEquals(File(home, "work/installers"), paths.installerCacheDirectory)
        Assertions.assertEquals(File(home, "work/temp"), paths.tempDirectory)
        Assertions.assertEquals(File(home, "modpacks"), paths.modpacksDirectory)
        Assertions.assertEquals(File(home, "server_files"), paths.serverFilesDirectory)
        Assertions.assertEquals(File(home, "server_files/properties"), paths.propertiesDirectory)
        Assertions.assertEquals(File(home, "server_files/icons"), paths.iconsDirectory)
        Assertions.assertEquals(File(home, "server_files/server.properties"), paths.defaultServerProperties)
        Assertions.assertEquals(File(home, "server_files/server-icon.png"), paths.defaultServerIcon)
        Assertions.assertEquals(File(home, "plugins"), paths.pluginsDirectory)
        Assertions.assertEquals(File(home, "plugins/config"), paths.pluginsConfigsDirectory)
    }

    /**
     * Pins that every version-manifest file resides in the manifests-directory under its
     * well-known name.
     */
    @Test
    fun manifestFilesResideInManifestsDirectory(@TempDir tempDir: File) {
        scratchPreferences.put(PathsConfig.HOME_DIRECTORY_KEY, tempDir.absolutePath)
        val paths = pathsConfig()
        val manifests = File(tempDir.absoluteFile, "manifests")
        Assertions.assertEquals(File(manifests, "minecraft-manifest.json"), paths.minecraftVersionManifest)
        Assertions.assertEquals(File(manifests, "forge-manifest.json"), paths.forgeVersionManifest)
        Assertions.assertEquals(File(manifests, "fabric-manifest.xml"), paths.fabricVersionManifest)
        Assertions.assertEquals(File(manifests, "fabric-installer-manifest.xml"), paths.fabricInstallerManifest)
        Assertions.assertEquals(File(manifests, "fabric-intermediaries-manifest.json"), paths.fabricIntermediariesManifest)
        Assertions.assertEquals(File(manifests, "quilt-manifest.xml"), paths.quiltVersionManifest)
        Assertions.assertEquals(File(manifests, "quilt-installer-manifest.xml"), paths.quiltInstallerManifest)
        Assertions.assertEquals(File(manifests, "legacy-fabric-game-manifest.json"), paths.legacyFabricGameManifest)
        Assertions.assertEquals(File(manifests, "legacy-fabric-loader-manifest.json"), paths.legacyFabricLoaderManifest)
        Assertions.assertEquals(File(manifests, "legacy-fabric-installer-manifest.xml"), paths.legacyFabricInstallerManifest)
        Assertions.assertEquals(File(manifests, "neoforge-manifest.xml"), paths.oldNeoForgeVersionManifest)
        Assertions.assertEquals(File(manifests, "neoforge-manifest-new.xml"), paths.newNeoForgeVersionManifest)
        Assertions.assertEquals(File(manifests, "mcserver"), paths.minecraftServerManifestsDirectory)
    }

    /**
     * Pins that the default script-templates reside in the server_files-directory.
     */
    @Test
    @Suppress("DEPRECATION")
    fun defaultScriptTemplatesResideInServerFilesDirectory(@TempDir tempDir: File) {
        scratchPreferences.put(PathsConfig.HOME_DIRECTORY_KEY, tempDir.absolutePath)
        val paths = pathsConfig()
        val serverFiles = File(tempDir.absoluteFile, "server_files")
        Assertions.assertEquals(File(serverFiles, "default_template.sh"), paths.defaultShellScriptTemplate)
        Assertions.assertEquals(File(serverFiles, "default_template.fish"), paths.defaultFishScriptTemplate)
        Assertions.assertEquals(File(serverFiles, "default_template.ps1"), paths.defaultPowerShellScriptTemplate)
        Assertions.assertEquals(File(serverFiles, "default_template.bat"), paths.defaultBatchScriptTemplate)
        Assertions.assertEquals(File(serverFiles, "default_java_template.sh"), paths.defaultJavaShellScriptTemplate)
        Assertions.assertEquals(File(serverFiles, "default_java_template.fish"), paths.defaultJavaFishScriptTemplate)
        Assertions.assertEquals(File(serverFiles, "default_java_template.ps1"), paths.defaultJavaPowerShellScriptTemplate)
        Assertions.assertEquals(File(serverFiles, "default_java_template.bat"), paths.defaultJavaBatchScriptTemplate)
    }

    /**
     * Pins the server-packs directory override: the default and the literal "./server-packs"
     * resolve to the home-relative default, a custom path is honored, and the setter persists.
     */
    @Test
    fun serverPacksDirectoryHonorsOverrideAndFallsBackToDefault(@TempDir tempDir: File) {
        scratchPreferences.put(PathsConfig.HOME_DIRECTORY_KEY, tempDir.absolutePath)
        val store = PropertyStore()
        val paths = pathsConfig(store)
        Assertions.assertEquals(File(tempDir.absoluteFile, "server-packs"), paths.serverPacksDirectory)

        store.define(PathsConfig.SERVER_PACKS_DIRECTORY_KEY, "./server-packs")
        Assertions.assertEquals(File(tempDir.absoluteFile, "server-packs"), paths.serverPacksDirectory)

        val customServerPacks = File(tempDir, "elsewhere")
        paths.serverPacksDirectory = customServerPacks
        Assertions.assertEquals(customServerPacks.absoluteFile, paths.serverPacksDirectory)
        Assertions.assertEquals(
            customServerPacks.absolutePath,
            store.properties.getProperty(PathsConfig.SERVER_PACKS_DIRECTORY_KEY)
        )
    }

    /**
     * Pins the Tomcat base-directory quirk: reading always resets a deviating value back to the
     * home-directory, making the home-directory the only effective base-directory.
     */
    @Test
    fun tomcatBaseDirectoryAlwaysResetsToHomeDirectory(@TempDir tempDir: File) {
        scratchPreferences.put(PathsConfig.HOME_DIRECTORY_KEY, tempDir.absolutePath)
        val store = PropertyStore()
        val paths = pathsConfig(store)
        // QUIRK: a deviating Tomcat base-directory is reset to the home-directory on read.
        store.define(PathsConfig.TOMCAT_BASE_DIRECTORY_KEY, File(tempDir, "elsewhere").absolutePath)
        Assertions.assertEquals(tempDir.absoluteFile, paths.tomcatBaseDirectory)
        Assertions.assertEquals(tempDir.absoluteFile, paths.defaultTomcatBaseDirectory())
    }

    /**
     * Pins that the Tomcat logs-directory falls back to the logs-directory when the configured
     * directory is not writable, and honors writable configured directories.
     */
    @Test
    fun tomcatLogsDirectoryFallsBackWhenNotWritable(@TempDir tempDir: File) {
        scratchPreferences.put(PathsConfig.HOME_DIRECTORY_KEY, tempDir.absolutePath)
        val store = PropertyStore()
        val paths = pathsConfig(store)
        store.define(PathsConfig.TOMCAT_LOGS_DIRECTORY_KEY, File(tempDir, "does-not-exist").absolutePath)
        Assertions.assertEquals(File(tempDir.absoluteFile, "logs"), paths.tomcatLogsDirectory)

        val writableLogs = File(tempDir, "writable-logs")
        writableLogs.mkdirs()
        store.define(PathsConfig.TOMCAT_LOGS_DIRECTORY_KEY, writableLogs.absolutePath)
        Assertions.assertEquals(writableLogs.absoluteFile, paths.tomcatLogsDirectory)
        Assertions.assertEquals(File(tempDir.absoluteFile, "logs"), paths.defaultTomcatLogsDirectory())
    }

    /**
     * An empty Tomcat logs-directory means "not set" and falls back to the logs-directory. On Java 25 `File("")` is
     * the working directory, which is writable, so without the emptiness check it would be taken as configured.
     */
    @Test
    fun tomcatLogsDirectoryFallsBackWhenEmpty(@TempDir tempDir: File) {
        scratchPreferences.put(PathsConfig.HOME_DIRECTORY_KEY, tempDir.absolutePath)
        val store = PropertyStore()
        val paths = pathsConfig(store)
        store.define(PathsConfig.TOMCAT_LOGS_DIRECTORY_KEY, "")

        Assertions.assertEquals(File(tempDir.absoluteFile, "logs"), paths.tomcatLogsDirectory)
    }

    /**
     * A `-D` override must win over the dev-environment fallback.
     *
     * Without it, a host with no stored preference lands on `File("").absolutePath` — the working directory — and
     * `ApiWrapper.setup()` then *writes* into it (it copies README.md, CHANGELOG.md and the `server_files` templates
     * into the home directory). For a Gradle test JVM the working directory is the module's own source directory, so
     * a suite can overwrite checked-in files — `serverpackcreator-clientside/README.md`'s CLI guide replaced by the
     * bundled root README, which then fails `ClientsideReadmeFlagsTest`. The build points every test JVM at a scratch
     * home under `build/`, which only works if the override is honoured here.
     */
    @Test
    fun aSystemPropertyOverridesTheDevEnvironmentWorkingDirectory(@TempDir tempDir: File) {
        val scratchHome = File(tempDir, "spc-test-home")
        System.setProperty(PathsConfig.HOME_DIRECTORY_KEY, scratchHome.absolutePath)

        val paths = pathsConfig()

        Assertions.assertEquals(
            scratchHome.absoluteFile,
            paths.homeDirectory,
            "the -D override must beat the working-directory fallback, or a test JVM writes into the source tree"
        )
        Assertions.assertEquals(
            File(scratchHome.absoluteFile, "server_files"),
            paths.serverFilesDirectory,
            "derived directories must follow the overridden home"
        )
    }

    /**
     * The `-D` override must **not** be written into the stored preference.
     *
     * The getter persists whatever it resolves, so without this an override — which is by nature temporary, and which
     * the build sets for every test JVM — would quietly replace the user's durable home directory, and every later
     * read, including from another process sharing the node, would inherit it. Found when the app's `--home` test
     * started failing: `CommandlineParser` stored a home, and the next `ApiProperties` read overwrote it with the
     * build's override.
     */
    @Test
    fun aSystemPropertyOverrideIsNotPersistedIntoThePreference(@TempDir tempDir: File) {
        val storedHome = File(tempDir, "storedByTheUser").apply { mkdirs() }
        val overriddenHome = File(tempDir, "temporaryOverride")
        scratchPreferences.put(PathsConfig.HOME_DIRECTORY_KEY, storedHome.absolutePath)
        System.setProperty(PathsConfig.HOME_DIRECTORY_KEY, overriddenHome.absolutePath)

        Assertions.assertEquals(overriddenHome.absoluteFile, pathsConfig().homeDirectory, "the override must be used")
        Assertions.assertEquals(
            storedHome.absolutePath,
            scratchPreferences.get(PathsConfig.HOME_DIRECTORY_KEY, null),
            "the durable preference must still hold what the user set, not the override"
        )

        // And with the override gone, the stored preference is what resolves again.
        System.clearProperty(PathsConfig.HOME_DIRECTORY_KEY)
        Assertions.assertEquals(storedHome.absoluteFile, pathsConfig().homeDirectory)
    }

    /**
     * A source build must not adopt a working directory it cannot write to.
     *
     * `systemd` starts a unit in `/` unless the unit sets `WorkingDirectory=`, and every locally built artifact is a
     * source build (`gradle.properties` carries `version=dev`, so `Implementation-Version` is `dev` and
     * [de.griefed.serverpackcreator.api.ApiProperties.devBuild] is true). The two together resolve the home to `/`,
     * where *every* write fails — the daemon dies with `java.io.FileNotFoundException: /log4j2.xml`, a message
     * naming neither the home directory nor the working directory it came from.
     *
     * The unwritable directory here is one that does not exist, which is how
     * [tomcatLogsDirectoryFallsBackWhenNotWritable] gets the same signal: `canWrite()` is false for a missing path
     * whatever the user id, so the pin holds when the suite runs as root and a `setWritable(false)` one would not.
     */
    @Test
    fun theDevEnvironmentFallbackSkipsAnUnwritableWorkingDirectory(@TempDir tempDir: File) {
        val unwritableWorkingDirectory = File(tempDir, "not-there").absoluteFile
        val userHome = File(tempDir, "user-home").apply { mkdirs() }
        val realUserHome = System.getProperty("user.home")
        System.setProperty("user.home", userHome.absolutePath)

        try {
            val resolved = pathsConfig(workingDirectory = unwritableWorkingDirectory).homeDirectory

            Assertions.assertNotEquals(
                unwritableWorkingDirectory,
                resolved,
                "a working directory SPC cannot write to must not become its home — this is the `/` a systemd " +
                    "unit without WorkingDirectory= hands a source build"
            )
            Assertions.assertEquals(
                File(userHome, "ServerPackCreator").absoluteFile,
                resolved,
                "resolution must fall through to the next candidate, the user's home"
            )
            Assertions.assertTrue(resolved.canWrite(), "whatever it settles on has to be writable")
        } finally {
            System.setProperty("user.home", realUserHome)
        }
    }

    /** A blank override is a misconfiguration and must not be taken for "use the filesystem root". */
    @Test
    fun aBlankSystemPropertyIsIgnored() {
        System.setProperty(PathsConfig.HOME_DIRECTORY_KEY, "   ")

        Assertions.assertEquals(File("").absoluteFile, pathsConfig().homeDirectory)
    }
}
