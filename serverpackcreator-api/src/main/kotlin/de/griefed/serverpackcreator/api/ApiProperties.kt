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
package de.griefed.serverpackcreator.api

import de.comahe.i18n4k.Locale
import de.comahe.i18n4k.config.I18n4kConfigDefault
import de.comahe.i18n4k.i18n4k
import de.comahe.i18n4k.toTag
import de.griefed.serverpackcreator.api.config.ExclusionFilter
import de.griefed.serverpackcreator.api.config.SupportedModloaders
import de.griefed.serverpackcreator.api.settings.*
import de.griefed.serverpackcreator.api.utilities.common.JarInformation
import de.griefed.serverpackcreator.api.utilities.common.ListUtilities
import de.griefed.serverpackcreator.api.utilities.common.create
import de.griefed.serverpackcreator.api.utilities.common.readText
import de.griefed.serverpackcreator.api.utilities.common.testFileWrite
import org.apache.logging.log4j.core.Core
import org.apache.logging.log4j.core.LoggerContext
import org.apache.logging.log4j.core.config.Configuration
import org.apache.logging.log4j.core.config.ConfigurationFactory
import org.apache.logging.log4j.core.config.ConfigurationSource
import org.apache.logging.log4j.core.config.Order
import org.apache.logging.log4j.core.config.plugins.Plugin
import org.apache.logging.log4j.core.config.xml.XmlConfiguration
import org.apache.logging.log4j.kotlin.cachedLoggerOf
import java.io.File
import java.io.IOException
import java.net.URL
import java.util.*
import java.util.prefs.Preferences

/**
 * Base settings of ServerPackCreator, such as working directories, default list of clientside-only
 * mods, default list of directories to include in a server pack, script templates, java paths and
 * much more.
 *
 * [propertiesFile] — serverpackcreator.properties-file containing settings and configurations to load the API
 * with.
 *
 * @author Griefed
 */
@Suppress("unused")
@Plugin(name = "ServerPackCreatorConfigFactory", category = Core.CATEGORY_NAME)
@Order(50)
class ApiProperties(propertiesFile: File = File("serverpackcreator.properties")) : ConfigurationFactory() {
    private val log by lazy { cachedLoggerOf(this.javaClass) }

    /**
     * Property-storage core handling file-loading, typed accessors and saving. ApiProperties orchestrates
     * load-ordering and domain-semantics on top of it.
     */
    private val store = PropertyStore()
    private val internalProps = store.properties
    private val spcPreferences = Preferences.userRoot().node(resolvePreferencesNode())
    private val serverPackCreatorProperties = "serverpackcreator.properties"
    private val jarInformation: JarInformation = JarInformation(this.javaClass)
    private val jarFolderProperties: File = File(jarInformation.jarFolder.absoluteFile, serverPackCreatorProperties)

    private val pConfigurationFallbackModsList =
        "de.griefed.serverpackcreator.configuration.fallbackmodslist"
    private val pConfigurationFallbackModsListRegex =
        "de.griefed.serverpackcreator.configuration.fallbackmodslist.regex"
    private val pConfigurationFallbackModsWhiteList =
        "de.griefed.serverpackcreator.configuration.modswhitelist"
    private val pConfigurationHasteBinServerUrl =
        "de.griefed.serverpackcreator.configuration.hastebinserver"
    private val pConfigurationDirectoriesServerPacks =
        "de.griefed.serverpackcreator.configuration.directories.serverpacks"


    private val suffixes = arrayOf(".xml")

    /**
     * Default home-directory for ServerPackCreator. The directory containing the
     * ServerPackCreator JAR.
     *
     * @author Griefed
     */
    val home: File = jarInformation.jarFolder.absoluteFile

    /**
     * Settings-group for server pack generation: mod-lists, directory in-/exclusions,
     * cleanup-files, ZIP-exclusions, exclusion-filter, generation-flags and Aikar's flags.
     * Prefer accessing these values through this group; the individual properties on
     * ApiProperties remain as facade.
     */
    val generationConfig = GenerationConfig(store)

    /**
     * Settings-group for the timeouts applied to every outbound HTTP call. Prefer accessing these
     * values through this group; the individual properties on ApiProperties remain as facade.
     *
     * Declared here because it depends on nothing but [store] — and note that nothing in
     * ApiProperties itself reads it, so the declaration-order landmine (Kotlin initialises
     * properties in declaration order) does not bite: the only consumer is `WebUtilities`, which
     * reads it per call, long after construction.
     */
    val networkConfig = NetworkConfig(store)

    /**
     * Fallback-list of directories to include in a server pack.
     */
    val fallbackDirectoriesInclusion: TreeSet<String> get() = generationConfig.fallbackDirectoriesInclusion

    /**
     * Fallback-list of directories to exclude from a server pack.
     */
    val fallbackDirectoriesExclusion: TreeSet<String> get() = generationConfig.fallbackDirectoriesExclusion

    /**
     * Fallback-list of files to exclude from the server pack ZIP-archive.
     */
    val fallbackZipExclusions: TreeSet<String> get() = generationConfig.fallbackZipExclusions

    /**
     * Fallback-list of files to delete after a modloader-server installation.
     */
    val fallbackPostInstallCleanupFiles: TreeSet<String> get() = generationConfig.fallbackPostInstallCleanupFiles

    /**
     * Fallback-list of files to delete before a modloader-server installation.
     */
    val fallbackPreInstallCleanupFiles: TreeSet<String> get() = generationConfig.fallbackPreInstallCleanupFiles

    /**
     * Fallback Aikar's flags for the generated start-scripts.
     */
    val fallbackAikarsFlags: String get() = generationConfig.fallbackAikarsFlags

    /**
     * Shipped default for the update-check URL, used when no property overrides it.
     *
     * Every `fallback*` member below is the same idea: the value SPC falls back on when the corresponding property is
     * unset or invalid, delegated to whichever settings group owns it. They exist so a broken or missing
     * `serverpackcreator.properties` still yields a working configuration rather than an error.
     */
    val fallbackUpdateURL: String get() = UpdateConfig.FALLBACK_UPDATE_URL
    /** Default matching mode for clientside-mod exclusions (start/end/contains/regex). */
    val fallbackExclusionFilter: ExclusionFilter get() = generationConfig.fallbackExclusionFilter
    /** Whether an existing server pack is overwritten instead of the run aborting. */
    val fallbackOverwriteEnabled: Boolean get() = generationConfig.fallbackOverwriteEnabled
    /** Whether the generated Java-install helper scripts are refreshed on each generation. */
    val fallbackJavaScriptAutoupdateEnabled: Boolean get() = javaConfig.fallbackJavaScriptAutoupdateEnabled
    /** Whether update checks consider alpha/beta releases as well as stable ones. */
    val fallbackCheckingForPreReleasesEnabled: Boolean get() = updateConfig.fallbackCheckingForPreReleasesEnabled
    /** Whether the ZIP-exclusion list is applied when archiving a finished pack. */
    val fallbackZipFileExclusionEnabled: Boolean get() = generationConfig.fallbackZipFileExclusionEnabled
    /** Whether post-install cleanup runs, deleting installer leftovers from the finished pack. */
    val fallbackServerPackCleanupEnabled: Boolean get() = generationConfig.fallbackServerPackCleanupEnabled
    /** Whether Minecraft snapshots and pre-releases are offered alongside releases. */
    val fallbackMinecraftPreReleasesAvailabilityEnabled: Boolean get() = generationConfig.fallbackMinecraftPreReleasesAvailabilityEnabled
    /** Whether the mod scanners exclude clientside mods automatically, on top of the configured list. */
    val fallbackAutoExcludingModsEnabled: Boolean get() = generationConfig.fallbackAutoExcludingModsEnabled
    /** Cron expression for the web backend's generic cleanup job. */
    val fallbackCleanupSchedule: String get() = webserviceConfig.fallbackCleanupSchedule
    /** Cron expression for refreshing the cached version manifests. */
    val fallbackVersionSchedule: String get() = webserviceConfig.fallbackVersionSchedule
    /** Cron expression for pruning old records from the web backend's database. */
    val fallbackDatabaseCleanupSchedule: String get() = webserviceConfig.fallbackDatabaseCleanupSchedule
    /** Whether the web backend resets itself on its reset schedule. */
    val fallbackWebserviceResetEnabled: Boolean get() = webserviceConfig.fallbackResetEnabled
    /** Cron expression for the web backend's reset. */
    val fallbackWebserviceResetSchedule: String get() = webserviceConfig.fallbackResetSchedule
    /** Whether the web backend limits uploads per client address. */
    val fallbackWebserviceUploadLimitEnabled: Boolean get() = webserviceConfig.fallbackUploadLimitEnabled
    /** How many uploads one client address may make in any trailing hour. */
    val fallbackWebserviceUploadLimitHourly: Int get() = webserviceConfig.fallbackUploadLimitHourly
    /** Whether the web backend scans uploads with ClamAV. */
    val fallbackWebserviceScanEnabled: Boolean get() = webserviceConfig.fallbackScanEnabled
    /** The host clamd listens on. */
    val fallbackWebserviceScanHost: String get() = webserviceConfig.fallbackScanHost
    /** The TCP port clamd listens on. */
    val fallbackWebserviceScanPort: Int get() = webserviceConfig.fallbackScanPort
    /** How many seconds one scan may take in total. */
    val fallbackWebserviceScanTimeoutSeconds: Int get() = webserviceConfig.fallbackScanTimeoutSeconds
    /** Whether an upload proceeds unscanned while clamd cannot be reached. */
    val fallbackWebserviceScanFailOpen: Boolean get() = webserviceConfig.fallbackScanFailOpen
    /** How many uploads are scanned at once. */
    val fallbackWebserviceScanMaxConcurrent: Int get() = webserviceConfig.fallbackScanMaxConcurrent
    /** Whether an address that uploaded a threat is barred for a day. */
    val fallbackWebserviceBanUploaderIp: Boolean get() = webserviceConfig.fallbackBanUploaderIp
    /** The addresses and CIDR ranges whose uploads are never banned. */
    val fallbackWebserviceIpWhitelist: List<String> get() = webserviceConfig.fallbackIpWhitelist
    /** The addresses and CIDR ranges that may never upload. */
    val fallbackWebserviceIpBlacklist: List<String> get() = webserviceConfig.fallbackIpBlacklist
    /** Whether regenerating a pack updates the existing directory instead of creating a new one. */
    val fallbackUpdateServerPack: Boolean get() = generationConfig.fallbackUpdateServerPack
    private val trueFalseRegex = "^(true|false)$".toRegex()
    private val alphaBetaRegex = "^(.*alpha.*|.*beta.*)$".toRegex()
    /** i18n4k's mutable configuration, held here because the locale setting is applied through it. */
    val i18n4kConfig = I18n4kConfigDefault()

    /**
     * Settings-group for update- and release-tracking. Prefer accessing these values through
     * this group; the individual properties on ApiProperties remain as facade.
     */
    val updateConfig = UpdateConfig(store, generationConfig) { saveProperties(serverPackCreatorPropertiesFile) }

    /**
     * Settings-group for ServerPackCreators language. Prefer accessing these values through
     * this group; the individual properties on ApiProperties remain as facade.
     */
    val i18nConfig = I18nConfig(store, i18n4kConfig) { saveProperties(serverPackCreatorPropertiesFile) }

    /**
     * Settings-group for ServerPackCreators log-level. The log4j-XML machinery stays with
     * ApiProperties, which acts as log4j's ConfigurationFactory.
     */
    val loggingConfig = LoggingConfig(store) { level -> setLoggingLevel(level) }

    /**
     * String-list of clientside-only mods to exclude from server packs.
     */
    @Suppress("MemberVisibilityCanBePrivate")
    val clientsideMods: TreeSet<String> get() = generationConfig.clientsideMods

    /**
     * String-list of mods to include if present, regardless whether a match was found through [clientsideMods].
     */
    @Suppress("MemberVisibilityCanBePrivate")
    val modsWhitelist: TreeSet<String> get() = generationConfig.modsWhitelist

    /**
     * Regex-list of clientside-only mods to exclude from server packs.
     */
    @Suppress("MemberVisibilityCanBePrivate")
    val clientsideModsRegex: TreeSet<String> get() = generationConfig.clientsideModsRegex

    /**
     * Regex-list of mods to include if present, regardless whether a match was found throug [clientsideModsRegex].
     */
    @Suppress("MemberVisibilityCanBePrivate")
    val modsWhitelistRegex: TreeSet<String> get() = generationConfig.modsWhitelistRegex

    /**
     * Milliseconds to wait for an HTTP connection to be established before giving up. Facade for
     * [NetworkConfig.connectTimeout].
     */
    var networkConnectTimeout: Int
        get() = networkConfig.connectTimeout
        set(value) {
            networkConfig.connectTimeout = value
        }

    /**
     * Milliseconds a single read of a metadata response may block before the call gives up. Facade
     * for [NetworkConfig.readTimeout].
     */
    var networkReadTimeout: Int
        get() = networkConfig.readTimeout
        set(value) {
            networkConfig.readTimeout = value
        }

    /**
     * Milliseconds a single read of a file-download may block before the download is abandoned.
     * Facade for [NetworkConfig.downloadReadTimeout].
     */
    var networkDownloadReadTimeout: Int
        get() = networkConfig.downloadReadTimeout
        set(value) {
            networkConfig.downloadReadTimeout = value
        }

    /**
     * Modloaders supported by ServerPackCreator.
     */
    val supportedModloaders = SupportedModloaders.names

    /**
     * The folder containing the ServerPackCreator.exe or JAR-file.
     *
     * @author Griefed
     */
    fun getJarFolder() = jarInformation.jarFolder

    /**
     * Whether a .exe or JAR-file was used for running ServerPackCreator.
     *
     * @author Griefed
     */
    fun isExe() = jarInformation.isExe

    /**
     * The .exe or JAR-file of ServerPackCreator.
     *
     * @author Griefed
     */
    fun getJarFile() = jarInformation.jarFile

    /**
     * The name of the .exe or JAR-file.
     *
     * @author Griefed
     */
    fun getJarName(): String = jarInformation.jarFile.name

    /**
     * The Java version used to run ServerPackCreator.
     *
     * @author Griefed
     */
    fun getJavaVersion() = jarInformation.javaVersion

    /**
     * Architecture of the operating system on which ServerPackCreator is running on.
     *
     * Returns arch.
     *
     * @author Griefed
     */
    fun getOSArch() = jarInformation.osArch

    /**
     * The name of the operating system on which ServerPackCreator is running on.
     *
     * @author Griefed
     */
    fun getOSName() = jarInformation.osName

    /**
     * The version of the OS on which ServerPackCreator is running on.
     *
     * @author Griefed
     */
    fun getOSVersion() = jarInformation.osVersion

    /** This build's version from the jar manifest, or `dev` when running from a source build. */
    val apiVersion: String = javaClass.getPackage().implementationVersion ?: "dev"

    /**
     * Whether this is a source build. Widely consequential, not cosmetic: it turns on DEBUG logging, rewrites
     * `log4j2.xml` on every start, and makes the home directory fall back to the working directory.
     */
    val devBuild: Boolean
        get() {
            return apiVersion == "dev"
        }

    /** Whether this build is an alpha or beta, which relaxes the same behaviours as [devBuild]. */
    val preRelease: Boolean
        get() {
            return apiVersion.matches(alphaBetaRegex)
        }

    /** Config-format version stamped into generated `.conf` files, so migrations know what they are reading. */
    val configVersion: String = if (preRelease || devBuild) {
        "TEST"
    } else {
        "4"
    }

    /**
     * Only the first call to this property will return true if this is the first time ServerPackCreator is being run
     * on a given host. Any subsequent call will return false. Handle with care!
     *
     * @author Griefed
     */
    val firstRun: Boolean

    /** Log level SPC runs at. Setting it rewrites [log4jXml], so it takes effect without a restart. */
    var logLevel: String
        get() = loggingConfig.logLevel
        set(value) {
            loggingConfig.logLevel = value
        }

    /**
     * Directories to include in a server pack.
     */
    var directoriesToInclude: TreeSet<String>
        get() = generationConfig.directoriesToInclude
        set(value) {
            generationConfig.directoriesToInclude = value
        }

    /**
     * Directories to exclude from a server pack.
     */
    var directoriesToExclude: TreeSet<String>
        get() = generationConfig.directoriesToExclude
        set(value) {
            generationConfig.directoriesToExclude = value
        }

    /**
     * List of files to delete after a server pack server installation.
     */
    var postInstallCleanupFiles: TreeSet<String>
        get() = generationConfig.postInstallCleanupFiles
        set(value) {
            generationConfig.postInstallCleanupFiles = value
        }

    /**
     * List of files to delete before a server pack server installation.
     */
    var preInstallCleanupFiles: TreeSet<String>
        get() = generationConfig.preInstallCleanupFiles
        set(value) {
            generationConfig.preInstallCleanupFiles = value
        }

    /**
     * List of files to be excluded from ZIP-archives. Current filters are:
     *
     *  * `MINECRAFT_VERSION` - Will be replaced with the Minecraft version of the server pack
     *  * `MODLOADER` - Will be replaced with the modloader of the server pack
     *  * `MODLOADER_VERSION` - Will be replaced with the modloader version of the server pack
     *
     * Should you want these filters to be expanded, open an issue on [GitHub](https://github.com/Griefed/ServerPackCreator/issues)
     */
    var zipArchiveExclusions: TreeSet<String>
        get() = generationConfig.zipArchiveExclusions
        set(value) {
            generationConfig.zipArchiveExclusions = value
        }

    /**
     * Settings-group for Java-installations: the Java used for modloader-server installs, the
     * per-version java-paths for script-variables, path-validation and the script-autoupdate
     * flag. Prefer accessing these values through this group; the individual properties on
     * ApiProperties remain as facade.
     */
    val javaConfig = JavaConfig(store)

    /**
     * Paths to Java installations available to SPC for automatically updating the script
     * variables of a given server pack configuration. Key: Java version, value: path.
     */
    var javaPaths: HashMap<String, String>
        get() = javaConfig.javaPaths
        set(value) {
            javaConfig.javaPaths = value
        }

    /**
     * Read one value from SPC's `Preferences` node, or [def] when unset.
     *
     * **Landmine:** which node that is depends on `resolvePreferencesNode` — a host claiming its own node (the
     * grinder daemon, every test JVM) reads and writes a different store than the default installation, deliberately.
     */
    fun getPreference(pref: String, def: String? = null) : Optional<String> {
        return Optional.ofNullable(spcPreferences.get(pref, def))
    }

    /** Write one value into SPC's `Preferences` node. Same node caveat as [getPreference]. */
    fun storePreference(pref: String, value: String) {
        spcPreferences.put(pref, value)
        spcPreferences.sync()
    }

    /**
     * Default list of script templates used by ServerPackCreator.
     */
    @Deprecated("Deprecated as of 6.0.0", ReplaceWith("defaultStartScriptTemplates()"))
    @Suppress("DEPRECATION")
    fun defaultScriptTemplates(): List<File> = scriptTemplatesConfig.defaultScriptTemplates()

    /**
     * Deprecated list-based script-templates.
     */
    @Deprecated("Deprecated as of 6.0.0", ReplaceWith("startScriptTemplates"))
    @Suppress("DEPRECATION")
    var scriptTemplates: TreeSet<File>
        get() = scriptTemplatesConfig.scriptTemplates
        set(value) {
            scriptTemplatesConfig.scriptTemplates = value
        }

    /**
     * Default map of start-script templates: sh, ps1, bat.
     */
    fun defaultStartScriptTemplates(): HashMap<String, String> =
        scriptTemplatesConfig.defaultStartScriptTemplates()

    /**
     * Start-script templates to use during server pack generation, one entry per script-type.
     */
    var startScriptTemplates: HashMap<String, String>
        get() = scriptTemplatesConfig.startScriptTemplates
        set(value) {
            scriptTemplatesConfig.startScriptTemplates = value
        }

    /**
     * Default map of java-install-script templates: sh, ps1.
     */
    fun defaultJavaScriptTemplates(): HashMap<String, String> =
        scriptTemplatesConfig.defaultJavaScriptTemplates()

    /**
     * Java-install-script templates to use during server pack generation, one entry per
     * script-type.
     */
    var javaScriptTemplates: HashMap<String, String>
        get() = scriptTemplatesConfig.javaScriptTemplates
        set(value) {
            scriptTemplatesConfig.javaScriptTemplates = value
        }

    /**
     * The URL from which a .properties-file is read during updating of the fallback
     * clientside-mods list.
     */
    var updateUrl: URL
        get() = updateConfig.updateUrl
        set(value) {
            updateConfig.updateUrl = value
        }

    /**
     * The filter method with which to determine whether a user-specified clientside-only mod should
     * be excluded from the server pack. Available settings are:
     *
     *  * [ExclusionFilter.START]
     *  * [ExclusionFilter.END]
     *  * [ExclusionFilter.CONTAIN]
     *  * [ExclusionFilter.REGEX]
     *  * [ExclusionFilter.EITHER]
     */
    var exclusionFilter: ExclusionFilter
        get() = generationConfig.exclusionFilter
        set(value) {
            generationConfig.exclusionFilter = value
        }

    /**
     * Whether the search for available PreReleases is enabled or disabled. Depending on
     * `de.griefed.serverpackcreator.versioncheck.prerelease`, returns `true` if checks for available PreReleases are
     * enabled, `false` if no checks for available PreReleases should be made.
     */
    var isCheckingForPreReleasesEnabled: Boolean
        get() = updateConfig.isCheckingForPreReleasesEnabled
        set(value) {
            updateConfig.isCheckingForPreReleasesEnabled = value
        }

    /**
     * Whether the exclusion of files from the ZIP-archive of the server pack is enabled.
     */
    var isZipFileExclusionEnabled: Boolean
        get() = generationConfig.isZipFileExclusionEnabled
        set(value) {
            generationConfig.isZipFileExclusionEnabled = value
        }

    /**
     * Is auto excluding of clientside-only mods enabled.
     */
    var isAutoExcludingModsEnabled: Boolean
        get() = generationConfig.isAutoExcludingModsEnabled
        set(value) {
            generationConfig.isAutoExcludingModsEnabled = value
        }

    /**
     * Whether overwriting of already existing server packs is enabled.
     */
    var isServerPacksOverwriteEnabled: Boolean
        get() = generationConfig.isServerPacksOverwriteEnabled
        set(value) {
            generationConfig.isServerPacksOverwriteEnabled = value
        }

    /**
     * Whether cleanup procedures after server pack generation are enabled.
     */
    var isServerPackCleanupEnabled: Boolean
        get() = generationConfig.isServerPackCleanupEnabled
        set(value) {
            generationConfig.isServerPackCleanupEnabled = value
        }

    /**
     * Whether Minecraft pre-releases and snapshots are available to the user in, for example, the GUI.
     */
    var isMinecraftPreReleasesAvailabilityEnabled: Boolean
        get() = generationConfig.isMinecraftPreReleasesAvailabilityEnabled
        set(value) {
            generationConfig.isMinecraftPreReleasesAvailabilityEnabled = value
        }

    /**
     * Whether a server pack should be updated instead of cleanly generated.
     */
    var isUpdatingServerPacksEnabled: Boolean
        get() = generationConfig.isUpdatingServerPacksEnabled
        set(value) {
            generationConfig.isUpdatingServerPacksEnabled = value
        }

    /**
     * Paths an update must never delete, overwrite or put into the ZIP-archive, relative to the
     * server pack. A directory covers everything beneath it. See
     * [de.griefed.serverpackcreator.api.settings.GenerationConfig.updateProtectedPaths].
     */
    var updateProtectedPaths: TreeSet<String>
        get() = generationConfig.updateProtectedPaths
        set(value) {
            generationConfig.updateProtectedPaths = value
        }

    /**
     * Shipped default for [updateProtectedPaths].
     */
    val fallbackUpdateProtectedPaths: TreeSet<String>
        get() = generationConfig.fallbackUpdateProtectedPaths

    /**
     * Whether to automatically update the SPC_JAVA_SPC-placeholder in the script variables
     * table with a Java path matching the required Java version for the Minecraft server.
     */
    var isJavaScriptAutoupdateEnabled: Boolean
        get() = javaConfig.isJavaScriptAutoupdateEnabled
        set(value) {
            javaConfig.isJavaScriptAutoupdateEnabled = value
        }

    /**
     * Aikars Flags commonly used for Minecraft servers to improve performance in various places.
     */
    var aikarsFlags: String
        get() = generationConfig.aikarsFlags
        set(value) {
            generationConfig.aikarsFlags = value
        }

    /**
     * Web-service settings-group: database-URI and webservice-schedules. Prefer accessing these
     * through this group; the individual properties on ApiProperties remain as facade.
     */
    val webserviceConfig = WebserviceConfig(store)

    /**
     * Path to the database used by the webservice-side of ServerPackCreator.
     */
    var databaseUri: String
        get() = webserviceConfig.databaseUri
        set(value) {
            webserviceConfig.databaseUri = value
        }

    /**
     * Language used by ServerPackCreator.
     */
    var language: Locale
        get() = i18nConfig.language
        set(value) {
            i18nConfig.language = value
        }

    /**
     * URL to the HasteBin server where logs and configs are uploaded to.
     */
    var hasteBinServerUrl = "https://haste.zneix.eu/documents"
        get() {
            field = acquireProperty(pConfigurationHasteBinServerUrl, "https://haste.zneix.eu/documents")
            return field
        }
        set(value) {
            defineProperty(pConfigurationHasteBinServerUrl, value)
            field = value
            log.info("HasteBin documents endpoint set to: $field")
        }

    /**
     * Java installation used for installing the modloader server during server pack creation.
     */
    var javaPath: String
        get() = javaConfig.javaPath
        set(value) {
            javaConfig.javaPath = value
        }

    /**
     * Cron-schedule of the webservice's cleanup-job. Facade for [WebserviceConfig.cleanupSchedule].
     */
    var webserviceCleanupSchedule: String
        get() = webserviceConfig.cleanupSchedule
        set(value) {
            webserviceConfig.cleanupSchedule = value
        }

    /**
     * Cron-schedule of the webservice's version-refresh-job. Facade for
     * [WebserviceConfig.versionSchedule].
     */
    var webserviceVersionSchedule: String
        get() = webserviceConfig.versionSchedule
        set(value) {
            webserviceConfig.versionSchedule = value
        }

    /**
     * Cron-schedule of the webservice's file-cleanup-job. Facade for
     * [WebserviceConfig.databaseCleanupSchedule].
     */
    var webserviceDatabaseCleanupSchedule: String
        get() = webserviceConfig.databaseCleanupSchedule
        set(value) {
            webserviceConfig.databaseCleanupSchedule = value
        }

    /**
     * Whether the webservice resets itself on its schedule. Facade for [WebserviceConfig.resetEnabled].
     */
    var webserviceResetEnabled: Boolean
        get() = webserviceConfig.resetEnabled
        set(value) {
            webserviceConfig.resetEnabled = value
        }

    /**
     * Cron-schedule of the webservice's reset. Facade for [WebserviceConfig.resetSchedule].
     */
    var webserviceResetSchedule: String
        get() = webserviceConfig.resetSchedule
        set(value) {
            webserviceConfig.resetSchedule = value
        }

    /**
     * Whether the webservice limits uploads per client address. Facade for [WebserviceConfig.uploadLimitEnabled].
     */
    var webserviceUploadLimitEnabled: Boolean
        get() = webserviceConfig.uploadLimitEnabled
        set(value) {
            webserviceConfig.uploadLimitEnabled = value
        }

    /**
     * How many uploads one client address may make in any trailing hour. Facade for
     * [WebserviceConfig.uploadLimitHourly].
     */
    var webserviceUploadLimitHourly: Int
        get() = webserviceConfig.uploadLimitHourly
        set(value) {
            webserviceConfig.uploadLimitHourly = value
        }

    /** Whether the webservice scans every upload with ClamAV. Facade for [WebserviceConfig.scanEnabled]. */
    var webserviceScanEnabled: Boolean
        get() = webserviceConfig.scanEnabled
        set(value) {
            webserviceConfig.scanEnabled = value
        }

    /** The host clamd listens on. Facade for [WebserviceConfig.scanHost]. */
    var webserviceScanHost: String
        get() = webserviceConfig.scanHost
        set(value) {
            webserviceConfig.scanHost = value
        }

    /** The TCP port clamd listens on. Facade for [WebserviceConfig.scanPort]. */
    var webserviceScanPort: Int
        get() = webserviceConfig.scanPort
        set(value) {
            webserviceConfig.scanPort = value
        }

    /** How many seconds one scan may take in total. Facade for [WebserviceConfig.scanTimeoutSeconds]. */
    var webserviceScanTimeoutSeconds: Int
        get() = webserviceConfig.scanTimeoutSeconds
        set(value) {
            webserviceConfig.scanTimeoutSeconds = value
        }

    /** Whether an upload proceeds unscanned while clamd cannot be reached. Facade for [WebserviceConfig.scanFailOpen]. */
    var webserviceScanFailOpen: Boolean
        get() = webserviceConfig.scanFailOpen
        set(value) {
            webserviceConfig.scanFailOpen = value
        }

    /** How many uploads are scanned at once. Facade for [WebserviceConfig.scanMaxConcurrent]. */
    var webserviceScanMaxConcurrent: Int
        get() = webserviceConfig.scanMaxConcurrent
        set(value) {
            webserviceConfig.scanMaxConcurrent = value
        }

    /** Whether an address that uploaded a threat is barred for a day. Facade for [WebserviceConfig.banUploaderIp]. */
    var webserviceBanUploaderIp: Boolean
        get() = webserviceConfig.banUploaderIp
        set(value) {
            webserviceConfig.banUploaderIp = value
        }

    /** The addresses and CIDR ranges whose uploads are never banned. Facade for [WebserviceConfig.ipWhitelist]. */
    var webserviceIpWhitelist: List<String>
        get() = webserviceConfig.ipWhitelist
        set(value) {
            webserviceConfig.ipWhitelist = value
        }

    /** The addresses and CIDR ranges that may never upload. Facade for [WebserviceConfig.ipBlacklist]. */
    var webserviceIpBlacklist: List<String>
        get() = webserviceConfig.ipBlacklist
        set(value) {
            webserviceConfig.ipBlacklist = value
        }

    /**
     * The default webservice database-URI, for resetting the configuration to factory-state.
     */
    fun defaultWebserviceDatabase(): String = webserviceConfig.defaultDatabase()

    /**
     * Settings-group for ServerPackCreators home-directory and every directory and file derived
     * from it. Prefer accessing these values through this group; the individual properties on
     * ApiProperties remain as facade.
     */
    val pathsConfig = PathsConfig(store, spcPreferences, jarInformation, devBuild)

    /**
     * Settings-group for the start- and java-script-templates. Prefer accessing these values
     * through this group; the individual properties on ApiProperties remain as facade.
     */
    val scriptTemplatesConfig = ScriptTemplatesConfig(store, pathsConfig)

    /**
     * ServerPackCreators home-directory, in which all important files and folders are stored in.
     */
    var homeDirectory: File
        get() = pathsConfig.homeDirectory
        set(value) {
            pathsConfig.homeDirectory = value
        }

    /**
     * The serverpackcreator.properties-file of the currently running instance.
     */
    val serverPackCreatorPropertiesFile: File get() = pathsConfig.serverPackCreatorPropertiesFile

    /**
     * Overrides-file which overrides any property set in the regular properties-file.
     */
    val overridesPropertiesFile: File get() = pathsConfig.overridesPropertiesFile

    /**
     * Default configuration-file for a server pack generation in the home-directory.
     */
    val defaultConfig: File get() = pathsConfig.defaultConfig

    /**
     * Directory in which GUI-created configurations are saved by default.
     */
    val configsDirectory: File get() = pathsConfig.configsDirectory

    /**
     * Base-directory for Tomcat, used by the webservice-side of ServerPackCreator.
     */
    var tomcatBaseDirectory: File
        get() = pathsConfig.tomcatBaseDirectory
        set(value) {
            pathsConfig.tomcatBaseDirectory = value
        }

    /**
     * The default Tomcat base-directory: the home-directory.
     */
    fun defaultTomcatBaseDirectory(): File = pathsConfig.defaultTomcatBaseDirectory()

    /**
     * The default server-packs directory: server-packs inside the home-directory.
     */
    fun defaultServerPacksDirectory(): File = pathsConfig.defaultServerPacksDirectory()

    /**
     * Directory in which generated server packs and their ZIP-archives are stored.
     */
    var serverPacksDirectory: File
        get() = pathsConfig.serverPacksDirectory
        set(value) {
            pathsConfig.serverPacksDirectory = value
        }

    /**
     * Storage-location for logs created by ServerPackCreator.
     */
    val logsDirectory: File get() = pathsConfig.logsDirectory

    /**
     * Logs-directory for Tomcat, used by the webservice-side of ServerPackCreator.
     */
    var tomcatLogsDirectory: File
        get() = pathsConfig.tomcatLogsDirectory
        set(value) {
            pathsConfig.tomcatLogsDirectory = value
        }

    /**
     * The default Tomcat logs-directory: logs inside the home-directory.
     */
    fun defaultTomcatLogsDirectory(): File = pathsConfig.defaultTomcatLogsDirectory()

    /**
     * Directory to which default/fallback version-manifests are copied during startup.
     */
    val manifestsDirectory: File get() = pathsConfig.manifestsDirectory

    /**
     * The Fabric intermediaries-manifest, used by Quilt, Fabric and LegacyFabric.
     */
    val fabricIntermediariesManifest: File get() = pathsConfig.fabricIntermediariesManifest

    /**
     * The LegacyFabric game-version manifest.
     */
    val legacyFabricGameManifest: File get() = pathsConfig.legacyFabricGameManifest

    /**
     * The LegacyFabric loader-manifest.
     */
    val legacyFabricLoaderManifest: File get() = pathsConfig.legacyFabricLoaderManifest

    /**
     * The LegacyFabric installer-manifest.
     */
    val legacyFabricInstallerManifest: File get() = pathsConfig.legacyFabricInstallerManifest

    /**
     * The Fabric installer-manifest.
     */
    val fabricInstallerManifest: File get() = pathsConfig.fabricInstallerManifest

    /**
     * The Quilt version-manifest.
     */
    val quiltVersionManifest: File get() = pathsConfig.quiltVersionManifest

    /**
     * The Quilt installer-manifest.
     */
    val quiltInstallerManifest: File get() = pathsConfig.quiltInstallerManifest

    /**
     * The Forge version-manifest.
     */
    val forgeVersionManifest: File get() = pathsConfig.forgeVersionManifest

    /**
     * The old NeoForge version-manifest, covering Minecraft 1.20.1 only.
     */
    val oldNeoForgeVersionManifest: File get() = pathsConfig.oldNeoForgeVersionManifest

    /**
     * The new NeoForge version-manifest.
     */
    val newNeoForgeVersionManifest: File get() = pathsConfig.newNeoForgeVersionManifest

    /**
     * The Fabric version-manifest.
     */
    val fabricVersionManifest: File get() = pathsConfig.fabricVersionManifest

    /**
     * Directory in which Minecraft-server manifests are stored.
     */
    val minecraftServerManifestsDirectory: File get() = pathsConfig.minecraftServerManifestsDirectory

    /**
     * The Minecraft version-manifest.
     */
    val minecraftVersionManifest: File get() = pathsConfig.minecraftVersionManifest

    /**
     * Work-directory for storage of files and folders required temporarily during any operation.
     */
    val workDirectory: File get() = pathsConfig.workDirectory

    /**
     * Caching-directory for various types of installers.
     */
    val installerCacheDirectory: File get() = pathsConfig.installerCacheDirectory

    /**
     * Temp-directory storing files and folders required temporarily during a run.
     */
    val tempDirectory: File get() = pathsConfig.tempDirectory

    /**
     * Modpacks-directory in which uploaded modpack-archives and extracted modpacks are stored.
     */
    val modpacksDirectory: File get() = pathsConfig.modpacksDirectory

    /**
     * Directory in which default server-files are stored in.
     */
    val serverFilesDirectory: File get() = pathsConfig.serverFilesDirectory

    /**
     * The default shell-template for the modded server start-scripts.
     */
    val defaultShellScriptTemplate: File get() = pathsConfig.defaultShellScriptTemplate

    /**
     * The default fish-template for the modded server start-scripts.
     */
    val defaultFishScriptTemplate: File get() = pathsConfig.defaultFishScriptTemplate

    /**
     * The default PowerShell-template for the modded server start-scripts.
     */
    val defaultPowerShellScriptTemplate: File get() = pathsConfig.defaultPowerShellScriptTemplate

    /**
     * The default Batch-template for the modded server start-scripts.
     */
    val defaultBatchScriptTemplate: File get() = pathsConfig.defaultBatchScriptTemplate

    /**
     * The default shell-template for the java-install scripts.
     */
    val defaultJavaShellScriptTemplate: File get() = pathsConfig.defaultJavaShellScriptTemplate

    /**
     * The default fish-template for the java-install scripts.
     */
    val defaultJavaFishScriptTemplate: File get() = pathsConfig.defaultJavaFishScriptTemplate

    /**
     * The default PowerShell-template for the java-install scripts.
     */
    val defaultJavaPowerShellScriptTemplate: File get() = pathsConfig.defaultJavaPowerShellScriptTemplate

    /**
     * The path a Batch template for the java-install scripts would have - see the deprecation.
     */
    @Deprecated(
        "No Batch java-installer template exists; the Batch start script delegates to PowerShell.",
        ReplaceWith("defaultJavaPowerShellScriptTemplate")
    )
    @Suppress("DEPRECATION")
    val defaultJavaBatchScriptTemplate: File get() = pathsConfig.defaultJavaBatchScriptTemplate

    /**
     * Directory in which properties for quick selection are stored and retrieved.
     */
    val propertiesDirectory: File get() = pathsConfig.propertiesDirectory

    /**
     * Directory in which icons for quick selection are stored and retrieved.
     */
    val iconsDirectory: File get() = pathsConfig.iconsDirectory

    /**
     * Default server.properties-file used by Minecraft servers.
     */
    val defaultServerProperties: File get() = pathsConfig.defaultServerProperties

    /**
     * Default server-icon.png-file used by Minecraft servers.
     */
    val defaultServerIcon: File get() = pathsConfig.defaultServerIcon

    /**
     * The shipped `variables.txt` template that server-pack generation fills in. Lives in the `server_files`-directory
     * inside ServerPackCreator's home-directory, like the start-script templates.
     */
    val defaultVariablesTemplate: File get() = pathsConfig.defaultVariablesTemplate

    /**
     * Directory in which plugins for ServerPackCreator are to be placed in.
     */
    val pluginsDirectory: File get() = pathsConfig.pluginsDirectory

    /**
     * Directory in which plugin-specific configurations are stored in.
     */
    val pluginsConfigsDirectory: File get() = pathsConfig.pluginsConfigsDirectory

    /**
     * Loads the given properties-file into [props] via the [store], dropping blank values and
     * tracking the file for later saving.
     */
    private fun loadFile(propertiesFile: File, props: Properties) {
        store.loadInto(propertiesFile, props)
    }

    /**
     * Loads the overrides-properties directly into the store, replacing already-loaded values.
     */
    fun loadOverrides(properties: File = overridesPropertiesFile) {
        store.loadOverrides(properties)
    }

    /**
     * Load properties using the default file path.
     * Only call this method on an already initialized ApiProperties-object.
     *
     * @author Griefed
     */
    fun loadProperties(saveProps: Boolean = true) {
        loadProperties(serverPackCreatorPropertiesFile, saveProps)
    }

    /**
     * Reload from a specific properties-file.
     *
     * @author Griefed
     */
    fun loadProperties(
        /** The properties-file with which to loadProperties the settings and configuration. */
        propertiesFile: File = File(serverPackCreatorProperties).absoluteFile,
        saveProps: Boolean = true
    ) {
        val props = Properties()
        val jarFolderFile = File(jarInformation.jarFolder.absoluteFile, serverPackCreatorProperties).absoluteFile
        val serverPackCreatorHomeDir = File(home, "ServerPackCreator").absoluteFile
        val homeDirFile = File(serverPackCreatorHomeDir, serverPackCreatorProperties).absoluteFile
        val relativeDirFile = File(serverPackCreatorProperties).absoluteFile

        // Load the properties file from the classpath, providing default values.
        try {
            javaClass.getResourceAsStream("/$serverPackCreatorProperties").use {
                props.load(it)
            }
            log.info("Loaded properties from classpath.")
        } catch (ex: Exception) {
            log.error("Couldn't read properties from classpath.", ex)
        }

        // If our properties-file exists in SPCs home directory, load it.
        loadFile(jarFolderFile, props)
        // If our properties-file exists in the users home dir ServerPackCreator-dir, load it.
        loadFile(homeDirFile, props)
        // If our properties-file in the directory from which the user is executing SPC exists, load it.
        loadFile(relativeDirFile, props)
        // Load the specified properties-file.
        loadFile(propertiesFile, props)

        internalProps.putAll(props)

        //Acquisition done, now, load from the home-directory
        loadFile(serverPackCreatorPropertiesFile, props)
        internalProps.putAll(props)

        internalProps.setProperty(PathsConfig.TOMCAT_BASE_DIRECTORY_KEY, homeDirectory.absolutePath)
        if (internalProps.getProperty(I18nConfig.LANGUAGE_KEY) != "en_GB") {
            changeLocale(Locale.of(internalProps.getProperty(I18nConfig.LANGUAGE_KEY)))
        }

        // Load all values from the overrides-properties
        loadOverrides(overridesPropertiesFile)

        if (updateFallback()) {
            log.info("Fallback lists updated.")
        } else {
            setFallbackModsList()
            setFallbackWhitelist()
        }
        if (saveProps) {
            //Store properties in the configured SPC home-directory
            saveProperties(serverPackCreatorPropertiesFile)
        }
    }

    /**
     * Set up our fallback list of clientside-only mods.
     *
     * @author Griefed
     */
    private fun setFallbackModsList() {
        generationConfig.loadFallbackModsList()
    }

    /**
     * Set up our fallback list of clientside-only mods.
     *
     * @author Griefed
     */
    private fun setFallbackWhitelist() {
        generationConfig.loadFallbackWhitelist()
    }

    /**
     * Get a property from our ApplicationProperties. If the property is not available, it is created
     * with the specified value, thus allowing subsequent calls.
     *
     * [key] — The key of the property to acquire. [defaultValue] — The default value for the specified key in case
     * the key is not present or empty. Returns the value stored in the specified key.
     *
     * @author Griefed
     */
    private fun acquireProperty(key: String, defaultValue: String) =
        store.acquire(key, defaultValue)

    /**
     * Set a property in our ApplicationProperties.
     *
     * [key] — The key in which to store the property. [value] — The value to store in the specified key.
     *
     * @author Griefed
     */
    private fun defineProperty(key: String, value: String): String =
        store.define(key, value)

    /**
     * Get a list from our properties.
     *
     * Returns the requested list.
     *
     * @author Griefed
     */
    private fun getListProperty(
        /** The key of the property which holds the comma-separated list. */
        key: String,
        /** The default value to set the property to in case it is undefined. */
        defaultValue: String
    ) = store.getList(key, defaultValue)

    /**
     * Join the [value] via usage of the [separator] and overwrite the [key].
     * @author Griefed
     */
    @Suppress("SameParameterValue")
    private fun setListProperty(key: String, value: List<String>, separator: String) {
        store.setList(key, value, separator)
    }

    /**
     * Get an integer from our properties.
     *
     * [key] — The key of the property which holds the comma-separated list. [defaultValue] — The default value to
     * set the property to in case it is undefined. Returns the requested integer.
     *
     * @author Griefed
     */
    @Suppress("SameParameterValue")
    private fun getIntProperty(key: String, defaultValue: Int) =
        store.getInt(key, defaultValue)

    /**
     * Set the integer property with the given [key] to the given [value].
     *
     * @author Griefed
     */
    @Suppress("SameParameterValue")
    private fun setIntProperty(key: String, value: Int) = store.setInt(key, value)

    /**
     * Get a list of files from our properties, with each file having a specific prefix.
     *
     * [key] — The key of the property which holds the comma-separated list. [defaultValue] — The default value to
     * set the property to in case it is undefined. [filePrefix] — The prefix every file should receive.
     *
     * @author Griefed
     */
    @Suppress("SameParameterValue")
    private fun getFileListProperty(key: String, defaultValue: String, filePrefix: String): List<File> =
        store.getFileList(key, defaultValue, filePrefix)

    /**
     * Get a boolean from our properties.
     *
     * [key] — The key of the property which holds the comma-separated list. [defaultValue] — The default value to
     * set the property to in case it is undefined. Returns the requested integer.
     *
     * @author Griefed
     */
    private fun getBoolProperty(key: String, defaultValue: Boolean) =
        store.getBool(key, defaultValue)

    /**
     * Set the integer property with the given [key] to the given [value].
     *
     * @author Griefed
     */
    private fun setBoolProperty(key: String, value: Boolean) = store.setBool(key, value)


    /**
     * Check the given path to a Java installation for validity and return it, if it is valid.
     * Invalid paths yield the automatically acquired system-Java.
     */
    fun acquireJavaPath(pathToJava: String? = null): String = javaConfig.acquireJavaPath(pathToJava)

    /**
     * Store the ApplicationProperties to disk, overwriting the existing one.
     *
     * [propertiesFile] — The file to store the properties to.
     *
     * @author Griefed
     */
    fun saveProperties(propertiesFile: File) {
        store.save(
            propertiesFile,
            alwaysWrite = serverPackCreatorPropertiesFile,
            removeKeys = listOf(pConfigurationFallbackModsListRegex)
        )
    }

    /**
     * Whether a viable path to a Java executable or binary has been configured for
     * ServerPackCreator.
     */
    fun javaAvailable() = javaConfig.javaAvailable()

    /**
     * Writes the specified locale from -lang your_locale to a lang.properties file to ensure every
     * subsequent start of serverpackcreator is executed using said locale.
     *
     * [locale] — The locale the user specified when they ran serverpackcreator with -lang -your_locale.
     *
     * @author Griefed
     */
    fun changeLocale(locale: Locale) = i18nConfig.changeLocale(locale)

    /**
     * Acquire the default fallback list of clientside-only mods. If
     * `de.griefed.serverpackcreator.serverpack.autodiscovery.filter` is set to
     * [ExclusionFilter.REGEX], a regex fallback list is returned.
     *
     * @author Griefed
     */
    fun clientSideMods() = generationConfig.clientSideMods()

    /**
     * Acquire the default fallback list of whitelisted mods. If
     * `de.griefed.serverpackcreator.serverpack.autodiscovery.filter` is set to
     * [ExclusionFilter.REGEX], a regex fallback list is returned.
     *
     * @author Griefed
     */
    fun whitelistedMods() = generationConfig.whitelistedMods()

    /**
     * Whether the fallback lists for clientside-mods and whitelisted mods have been updated.
     *
     * `true` if either was updated.
     */
    val fallbackUpdated: Boolean get() = updateConfig.fallbackUpdated

    /**
     * Update the fallback clientside-only mod-list and whitelist from the configured update-URL.
     *
     * Returns `true` if either fallback-list was updated.
     */
    fun updateFallback(): Boolean = updateConfig.updateFallback()

    /**
     * Store a custom property in the serverpackcreator.properties-file. Beware that every property you add
     * receives a prefix, to prevent clashes with any other properties.
     *
     * Said prefix consists of `custom.property.` followed by the property you specified coming in last.
     *
     * Say you have a value in the property `saved`, then the resulting property in the serverpackcreator.properties
     * would be:
     * * `custom.property.saved`
     *
     * @author Griefed
     */
    fun storeCustomProperty(property: String, value: String): String =
        store.storeCustomProperty(property, value)

    /**
     * Retrieve a custom property in the serverpackcreator.properties-file. Beware that every property you retrieve this
     * way contains a prefix, to prevent clashes with any other properties.
     *
     * Said prefix consists of `custom.property.` followed by the property you specified coming in last.
     *
     * Say you have a property `saved`, then the resulting property in the serverpackcreator.properties would be:
     * `custom.property.saved`
     *
     * @author Griefed
     */
    fun retrieveCustomProperty(property: String): String? =
        store.retrieveCustomProperty(property)

    /**
     * Get the path to the specified Java executable/binary, wrapped in an [Optional] for your
     * convenience.
     */
    fun javaPath(javaVersion: Int): Optional<String> = javaConfig.javaPath(javaVersion)

    /**
     * Get the path to the specified Java executable/binary, wrapped in an [Optional] for your
     * convenience.
     */
    fun javaPath(javaVersion: String): Optional<String> = javaConfig.javaPath(javaVersion)

    /**
     * Set the old version of ServerPackCreator used to perform necessary migrations between the old
     * and the current version.
     *
     * [version] — Old version used before upgrading to the current version.
     *
     * @author Griefed
     */
    fun setOldVersion(version: String) = updateConfig.setOldVersion(version)

    /**
     * Get the old version of ServerPackCreator used to perform necessary migrations between the old
     * and the current version.
     *
     * Returns the old version used before updating. Empty if this is the first run of ServerPackCreator.
     */
    fun oldVersion(): String = updateConfig.oldVersion()

    /**
     * Forget every properties file the store has loaded from.
     *
     * `PropertyStore` writes to **all** tracked files on every save, so a file loaded once keeps being rewritten for
     * the life of the process — which is how a daemon started from a checkout dropped a settings file into the
     * repository root. Call this when a host wants its saves confined to the file it just pointed SPC at.
     */
    fun clearPropertyFileList() {
        store.clearTrackedFiles()
    }

    private fun printSettings() {
        log.info("============================== PROPERTIES ==============================")
        log.info("Set Aikars flags to:   $aikarsFlags")
        log.info("Set database path to:  $databaseUri")
        log.info("Home directory set to: $homeDirectory")
        log.info("Language set to:       ${language.displayLanguage} (${language.toTag()})")
        log.info("Java path set to:      $javaPath")
        log.info("Set Tomcat base-directory to:       $tomcatBaseDirectory")
        log.info("Server packs directory set to:      $serverPacksDirectory")
        log.info("Set Tomcat logs-directory to:       $tomcatLogsDirectory")
        log.info("Checking for pre-releases set to:   $isCheckingForPreReleasesEnabled")
        log.info("Zip-file exclusion enabled set to:  $isZipFileExclusionEnabled")
        log.info("HasteBin documents endpoint set to: $hasteBinServerUrl")
        log.info("Directories which must always be included set to: $directoriesToInclude")
        log.info("Directories which must always be excluded set to: $directoriesToExclude")
        log.info("Cleanup of already existing server packs set to:  $isServerPackCleanupEnabled")
        log.info("Auto-discovery of clientside-only mods set to:    $isAutoExcludingModsEnabled")
        log.info("Overwriting of already existing server packs set to:        $isServerPacksOverwriteEnabled")
        log.info("Updating of already existing server packs set to:           $isUpdatingServerPacksEnabled")
        log.info("Paths protected from server pack updates set to:            $updateProtectedPaths")
        log.info("Minecraft pre-releases and snapshots available set to:      $isMinecraftPreReleasesAvailabilityEnabled")
        log.info("Files which must be excluded from ZIP-archives set to:      $zipArchiveExclusions")
        log.info("User specified clientside-only mod exclusion filter set to: $exclusionFilter")
        log.info("Automatically update SPC_JAVA_SPC-placeholder in script variables table set to: $isJavaScriptAutoupdateEnabled")
        log.info("Clientside-mods set to:")
        ListUtilities.printListToLogChunked(clientsideMods.toList(), 5, "    ", true)
        log.info("Regex clientside-mods-list set to:")
        ListUtilities.printListToLogChunked(clientsideModsRegex.toList(), 5, "    ", true)
        log.info("Available Java paths for scripts:")
        for ((key, value) in javaPaths) {
            log.info("    Java $key path: $value")
        }
        log.info("Using script templates:")
        for ((key, value) in startScriptTemplates) {
            log.info("    $key: $value")
        }
        log.info("============================== PROPERTIES ==============================")
    }

    /**
     * `log4j2.xml` beside the jar rather than in the home directory — [home] is the *jar folder*, not SPC's home.
     * Legacy install-location copy; [log4jXml] is the one logging actually reads.
     */
    val installLocationXml: File = File(home, "log4j2.xml")
    /** The `log4j2.xml` in SPC's home that logging is configured from; rewritten on a dev or pre-release build. */
    val log4jXml: File

    init {
        i18n4k = i18n4kConfig
        i18n4kConfig.defaultLocale = Locale.of("en_GB")
        loadProperties(propertiesFile, false)
        requireUsableHomeDirectory()
        log4jXml = File(homeDirectory, "log4j2.xml")
        try {
            var log4j: String
            val oldLogs = "<Property name=\"log-path\">logs</Property>"
            val newLogs = "<Property name=\"log-path\">${logsDirectory.absolutePath}</Property>"
            this.javaClass.getResourceAsStream("/log4j2.xml").use {
                log4j = it?.readText().toString()
                log4j = log4j.replace(oldLogs, newLogs)
                if (!log4jXml.isFile || devBuild || preRelease) {
                    log4jXml.writeText(log4j)
                }
            }
        } catch (ex: IOException) {
            println("Error reading/writing log4j2.xml.")
            ex.printStackTrace()
        }

        if (devBuild || preRelease) {
            logLevel = "DEBUG"
        } else {
            setLoggingLevel(logLevel)
        }

        firstRun = getBoolProperty("de.griefed.serverpackcreator.firstrun", true)
        setBoolProperty("de.griefed.serverpackcreator.firstrun", false)
        logsDirectory.create(createFileOrDir = true, asDirectory = true)
        serverFilesDirectory.create(createFileOrDir = true, asDirectory = true)
        propertiesDirectory.create(createFileOrDir = true, asDirectory = true)
        iconsDirectory.create(createFileOrDir = true, asDirectory = true)
        configsDirectory.create(createFileOrDir = true, asDirectory = true)
        workDirectory.create(createFileOrDir = true, asDirectory = true)
        tempDirectory.create(createFileOrDir = true, asDirectory = true)
        modpacksDirectory.create(createFileOrDir = true, asDirectory = true)
        serverPacksDirectory.create(createFileOrDir = true, asDirectory = true)
        pluginsDirectory.create(createFileOrDir = true, asDirectory = true)
        pluginsConfigsDirectory.create(createFileOrDir = true, asDirectory = true)
        manifestsDirectory.create(createFileOrDir = true, asDirectory = true)
        minecraftServerManifestsDirectory.create(createFileOrDir = true, asDirectory = true)
        installerCacheDirectory.create(createFileOrDir = true, asDirectory = true)
        printSettings()
        saveProperties(File(homeDirectory, serverPackCreatorProperties).absoluteFile)
    }

    /**
     * Fails fast when [homeDirectory] is not a directory this process may write to. Everything below is a write
     * into it — `log4j2.xml`, the properties-file, the logs and every derived directory — so continuing produces a
     * cascade of failures naming files nobody configured, each blaming the operation that tripped over the home
     * rather than the home itself. Probed by actually writing, since `canWrite()` lies about directories on Windows.
     */
    private fun requireUsableHomeDirectory() {
        val home = homeDirectory
        if (home.isDirectory && home.testFileWrite()) {
            return
        }
        throw IllegalStateException(
            "ServerPackCreator's home directory is not usable: ${home.absolutePath} — it is not a directory this " +
                "process may write to. Point it somewhere writable with -D${PathsConfig.HOME_DIRECTORY_KEY}=<directory>, or " +
                "correct the permissions. A service started without a working directory of its own inherits `/`, " +
                "which is the usual cause of this. The resolved value is remembered in the " +
                "'${resolvePreferencesNode()}' Preferences node, where a `-D` overrides it without replacing it."
        )
    }

    /**
     * Stamps [level] into [log4jXml] so it takes effect without a restart. Reports rather than throws when the file
     * cannot be read or written: a log level is a setting, and failing to record one must not take down the caller —
     * an unguarded read here turned an unwritable home into a fatal `FileNotFoundException` during construction.
     */
    private fun setLoggingLevel(level: String) {
        try {
            var loggingConfig = log4jXml.readText()
            loggingConfig = loggingConfig.replace(
                "<Property name=\"log-level-spc\">.*</Property>".toRegex(),
                "<Property name=\"log-level-spc\">${level.uppercase()}</Property>"
            )
            log4jXml.writeText(loggingConfig)
        } catch (ex: IOException) {
            log.error("Could not set the log level to $level in ${log4jXml.absolutePath}.", ex)
        }
    }

    /**
     * The preferences-node resolution used before any instance exists, the singleton accessor, and the
     * regex that identifies a pre-release version.
     */
    companion object {
        /**
         * This platform's file separator, exposed for callers that build paths as plain strings.
         *
         * @author Griefed
         */
        @JvmStatic
        fun getSeparator(): String {
            return File.separator
        }

        /**
         * The `Preferences` node ServerPackCreator stores its settings — most importantly the home directory — in,
         * unless overridden. Kept as-is so existing installations keep finding their settings.
         */
        const val DEFAULT_PREFERENCES_NODE = "ServerPackCreator"

        /** System property naming the `Preferences` node to use, for hosts that can set it in-process. */
        const val PREFERENCES_NODE_PROPERTY = "de.griefed.serverpackcreator.preferences.node"

        /** Environment variable naming the `Preferences` node to use, for launchers that cannot set a property. */
        const val PREFERENCES_NODE_ENV = "SPC_PREFERENCES_NODE"

        /**
         * Decide which `Preferences` node to store settings in: the [PREFERENCES_NODE_PROPERTY] system property
         * first, then the [PREFERENCES_NODE_ENV] environment variable, else [DEFAULT_PREFERENCES_NODE].
         *
         * **Why this is overridable at all:** the node is per-user and machine-wide, and
         * `PathsConfig.homeDirectory` re-reads it on every access while writing back what it resolved. With a single
         * hard-coded node, any SPC process could relocate any other running process's home directory — a test suite
         * moved a live grinder daemon's home into its own scratch directory and then deleted it, and equally, running
         * the suites moved the developer's own GUI home. Giving each host its own node makes that impossible.
         *
         * A blank override falls back to the default rather than being honoured: `userRoot().node("")` is the *root*
         * node, shared with every other Java application on the account.
         */
        @JvmStatic
        @JvmOverloads
        fun resolvePreferencesNode(
            /** The system-property value (injectable for tests). */
            property: String? = System.getProperty(PREFERENCES_NODE_PROPERTY),
            /** The environment-variable value (injectable for tests). */
            environment: String? = System.getenv(PREFERENCES_NODE_ENV)
        ): String = property?.takeIf { it.isNotBlank() }
            ?: environment?.takeIf { it.isNotBlank() }
            ?: DEFAULT_PREFERENCES_NODE
    }

    override fun getSupportedTypes(): Array<String> = suffixes

    /**
     * Depending on whether this is the first run of ServerPackCreator on a users machine, the default
     * log4j2 configuration may be present at different locations. The default one is the config
     * inside the home-directory of SPC, of which we will try to set up our logging with. If said file
     * fails for whatever reason, we will try to use a config inside the directory from which SPC was
     * executed. Should that fail, too, the config from the classpath is used, to ensure we always
     * have default configs available. Should that fail, too, though, log4j is set up with its own
     * default settings.
     *
     * [loggerContext] — logger context passed from log4j itself. [source] — configuration source passed from log4j
     * itself. Attempts to overwrite it are made, but if all else fails it is used to set up logging with log4j's
     * default config. Returns custom configuration with proper logs-directory set.
     *
     * @author Griefed
     */
    override fun getConfiguration(loggerContext: LoggerContext, source: ConfigurationSource): Configuration {
        val configSource: ConfigurationSource
        if (log4jXml.isFile) {
            try {
                return getXmlConfig(log4jXml, loggerContext)
            } catch (ex: IOException) {
                println("Couldn't parse $log4jXml.")
                ex.printStackTrace()
            }
        } else if (installLocationXml.isFile) {
            try {
                return getXmlConfig(installLocationXml, loggerContext)
            } catch (ex: IOException) {
                println("Couldn't parse $installLocationXml.")
                ex.printStackTrace()
            }
        }
        try {
            configSource = ConfigurationSource(this.javaClass.getResourceAsStream("/log4j2.xml")!!)
            return CustomXMLConfiguration(loggerContext, configSource)
        } catch (ex: IOException) {
            println("Couldn't parse resource log4j2.xml.")
            ex.printStackTrace()
        }
        return CustomXMLConfiguration(loggerContext, source)
    }

    private fun getXmlConfig(sourceFile: File, loggerContext: LoggerContext): CustomXMLConfiguration {
        val configSource: ConfigurationSource
        val stream = sourceFile.inputStream()
        configSource = ConfigurationSource(stream, sourceFile)
        val custom = CustomXMLConfiguration(loggerContext, configSource)
        stream.close()
        return custom
    }

    /**
     * Custom XmlConfiguration to pass our custom log4j2.xml config to log4j.
     *
     * Set up the XML configuration with the passed context and config source. For the config source
     * being used, [ApiProperties.getConfiguration] where
     * multiple attempts at creating a new private val log by lazy { cachedLoggerOf(this.javaClass) } using our own log4j2.xml are made
     * before the default log4j setup is used.
     *
     * [loggerContext] — logger context passed from log4j itself. [configSource] — configuration source passed from
     * [ApiProperties.getConfiguration].
     *
     * @author Griefed
     */
    class CustomXMLConfiguration(loggerContext: LoggerContext?, configSource: ConfigurationSource?) :
        XmlConfiguration(loggerContext, configSource)
}