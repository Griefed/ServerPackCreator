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
package de.griefed.serverpackcreator.app

import de.comahe.i18n4k.Locale
import de.griefed.serverpackcreator.api.utilities.common.JarInformation
import org.apache.logging.log4j.kotlin.cachedLoggerOf
import java.awt.GraphicsEnvironment
import java.io.File
import java.util.*

/**
 * The Commandline Parser checks the passed commandline arguments to determine the mode to run in.
 *
 * CLI arguments are checked in order of their priority, which you can find in [Mode].
 *
 * After the mode has been determined, you can acquire it with [CommandlineParser.mode].
 *
 *
 * If a specific language was passed using the `-lang`-argument, you can get it with [CommandlineParser.language].
 *
 * If ServerPackCreator was run with the `--setup`-argument specifying a `properties`-file to load into
 * [de.griefed.serverpackcreator.api.ApiProperties], you can get said file via
 * [CommandlineParser.propertiesFile]. Values are loaded from the specified file and subsequently stored in the local
 * `serverpackcreator.properties`-file inside ServerPackCreators home-directory.
 *
 * @author Griefed
 */
open class CommandlineParser(args: Array<String>, appInfo: JarInformation) {
    private val log by lazy { cachedLoggerOf(this.javaClass) }
    /** Which application the arguments select. Defaults to the GUI, so a double-clicked jar needs no arguments. */
    var mode: Mode = Mode.GUI
    /** Locale from `-lang`, or `null` to keep whatever is configured. */
    var language: Locale? = null
    /** The properties file to load, preferring an `overrides.properties` beside the jar when one exists. */
    var propertiesFile: File = if (File(appInfo.jarFolder, "overrides.properties").isFile) {
        File(appInfo.jarFolder, "overrides.properties")
    } else {
        File(appInfo.jarFolder, "serverpackcreator.properties")
    }
    /** The configuration to generate from, for a headless run. */
    var serverPackConfig : Optional<File> = Optional.empty()
    /** Where the generated server pack should land, overriding the configured directory. */
    var serverPackDestination : Optional<File> = Optional.empty()
    /** The modpack to derive a configuration from, for `-cgen`. */
    var modpackDirectory: Optional<File> = Optional.empty()
    /** The home directory to use, which every other path is resolved against. */
    var homeDir: Optional<File> = Optional.empty()
    /** The directory of jars `-scan` reads sideness from. */
    var scanDirectory: Optional<File> = Optional.empty()
    /** Which loader `-scan` should read those jars as; the descriptors differ per loader. */
    var scanLoader: String? = null
    /** Which Minecraft version `-scan` assumes, since it decides which Forge scanner applies. */
    var scanMinecraftVersion: String? = null
    /** The project link `-clientsidereport` assesses from metadata alone. */
    var clientsideLink: Optional<String> = Optional.empty()
    /** Where that report is written, or `null` for stdout. */
    var clientsideReportOutput: String? = null
    /** The project link `-verifyclientside` assesses with a real server boot as well as metadata. */
    var clientsideVerifyLink: Optional<String> = Optional.empty()
    /** Where that verification report is written, or `null` for stdout. */
    var clientsideVerifyOutput: String? = null
    /** The accepted report `-clientsideapply` inserts entries from. */
    var clientsideApplyReport: Optional<String> = Optional.empty()
    /** Override for the `GenerationConfig.kt` the apply step edits — the fallback list's Kotlin source. */
    var clientsideApplyGenerationConfig: String? = null
    /** Override for the `serverpackcreator.properties` the apply step edits alongside it. */
    var clientsideApplyProperties: String? = null

    init {
        val argsList = args.toList()

        /*
        * Check whether a language locale was specified by the user.
        * If none was specified, set LANG to null so the Optional returns false for isPresent(),
        * thus allowing us to use the locale set in the ApplicationProperties later on.
        */
        language = valueAfter(argsList, Mode.LANG)?.let { languageTag -> Locale.of(languageTag) }

        /*
        * Check whether the user wants to set the home-directory
        */
        if (argsList.any { entry -> isFlag(entry, Mode.HOME) }) {
            val setupFile = pathAfter(argsList, Mode.HOME)?.absoluteFile
            if (setupFile == null) {
                log.error("${Mode.HOME.argument()} requires the path to an existing directory.")
            } else if (!setupFile.isDirectory) {
                log.error("Home-directory ${setupFile.absolutePath} does not exist. Keeping the configured one.")
            } else {
                homeDir = Optional.of(setupFile)
            }
            if (homeDir.isPresent) {
                HomeDirectoryPreference.store(homeDir.get().absolutePath)
                log.info("Home-directory overwritten: ${homeDir.get().absolutePath}")
            }
        }

        run {
            /*
            * Check whether the user wanted us to print the help-text.
            */
            if (argsList.any { entry -> isFlag(entry, Mode.HELP) }) {
                mode = Mode.HELP
                return@run
            }

            /*
            * Check whether the user wants to check for update availability.
            */
            if (argsList.any { entry -> isFlag(entry, Mode.UPDATE) }) {
                mode = Mode.UPDATE
                return@run
            }

            /*
            * Check whether the user wants to check for update availability.
            */
            if (argsList.any { entry -> isFlag(entry, Mode.WITHALLINCONFIGDIR) }) {
                mode = Mode.WITHALLINCONFIGDIR
                return@run
            }

            /*
            * Check whether the user wants to scan a mods-directory for declared sideness.
            */
            if (argsList.any { entry -> isFlag(entry, Mode.SCAN) }) {
                val directoryArg = valueAfter(argsList, Mode.SCAN)
                // Java 25 reads an empty path as the working directory.
                if (!directoryArg.isNullOrEmpty() && File(directoryArg).isDirectory) {
                    scanDirectory = Optional.of(File(directoryArg))
                }
                scanLoader = optionValue(argsList, "--loader", "-l")
                scanMinecraftVersion = optionValue(argsList, "--minecraft", "-m")
                mode = Mode.SCAN
                return@run
            }

            /*
            * Check whether the user wants a clientside-only assessment of a CurseForge/Modrinth link.
            */
            if (argsList.any { entry -> isFlag(entry, Mode.CLIENTSIDE_REPORT) }) {
                val linkArg = valueAfter(argsList, Mode.CLIENTSIDE_REPORT)
                if (!linkArg.isNullOrBlank()) {
                    clientsideLink = Optional.of(linkArg)
                }
                clientsideReportOutput = optionValue(argsList, "--output", "-o")
                mode = Mode.CLIENTSIDE_REPORT
                return@run
            }

            /*
            * Check whether the user wants a clientside-only assessment including a server-boot test.
            */
            if (argsList.any { entry -> isFlag(entry, Mode.VERIFY_CLIENTSIDE) }) {
                val linkArg = valueAfter(argsList, Mode.VERIFY_CLIENTSIDE)
                if (!linkArg.isNullOrBlank()) {
                    clientsideVerifyLink = Optional.of(linkArg)
                }
                clientsideVerifyOutput = optionValue(argsList, "--output", "-o")
                mode = Mode.VERIFY_CLIENTSIDE
                return@run
            }

            /*
            * Check whether the user wants to apply a clientside-report's entries to the list files.
            */
            if (argsList.any { entry -> isFlag(entry, Mode.CLIENTSIDE_APPLY) }) {
                val reportArg = optionValue(argsList, "--report", "-r")
                    ?: valueAfter(argsList, Mode.CLIENTSIDE_APPLY)
                if (!reportArg.isNullOrBlank()) {
                    clientsideApplyReport = Optional.of(reportArg)
                }
                clientsideApplyGenerationConfig = optionValue(argsList, "--generation-config")
                clientsideApplyProperties = optionValue(argsList, "--properties")
                mode = Mode.CLIENTSIDE_APPLY
                return@run
            }

            /*
            * Check whether the user wants to generate a new serverpackcreator.conf from the commandline.
            */
            if (argsList.any { entry -> isFlag(entry, Mode.CGEN) }) {
                modpackDirectory = Optional.ofNullable(pathAfter(argsList, Mode.CGEN))
                mode = Mode.CGEN
                return@run
            }

            /*
            * Check whether the user wants to generate a specific server pack config from the commandline.
            */
            if (argsList.any { entry -> isFlag(entry, Mode.CONFIG) }) {
                serverPackConfig = Optional.ofNullable(pathAfter(argsList, Mode.CONFIG))
                serverPackDestination = Optional.ofNullable(pathAfter(argsList, Mode.DESTINATION))
                mode = Mode.CONFIG
                return@run
            }

            /*
            * Check whether the user wants to generate a specific server pack config from the commandline.
            */
            if (argsList.any { entry -> isFlag(entry, Mode.FEELINGLUCKY) }) {
                modpackDirectory = Optional.ofNullable(pathAfter(argsList, Mode.FEELINGLUCKY))
                serverPackDestination = Optional.ofNullable(pathAfter(argsList, Mode.DESTINATION))
                mode = Mode.FEELINGLUCKY
                return@run
            }

            /*
            * Check whether the user wants to run in commandline-mode or whether a GUI would not be supported.
            */
            if (argsList.any { entry -> isFlag(entry, Mode.CLI) }) {
                mode = Mode.CLI
                return@run
            }

            /*
            * Check whether the user wants ServerPackCreator to run as a webservice.
            */
            if (argsList.any { entry -> isFlag(entry, Mode.WEB) }) {
                mode = Mode.WEB
                return@run
            }

            /*
            * Check whether the user wants to use ServerPackCreators GUI.
            */
            if (argsList.any { entry -> isFlag(entry, Mode.GUI) } && !GraphicsEnvironment.isHeadless()) {
                mode = Mode.GUI
                return@run
            }

            /*
            * Check whether the user wants to set up and prepare the environment for subsequent runs.
            */
            if (argsList.any { entry -> isFlag(entry, Mode.SETUP) }) {
                pathAfter(argsList, Mode.SETUP)?.let { given ->
                    if (given.isFile) {
                        propertiesFile = given
                    } else {
                        log.error("Properties-file ${given.absolutePath} does not exist. Using ${propertiesFile.absolutePath}.")
                    }
                }
                mode = Mode.SETUP
                return@run
            }

            /*
            * Last but not least, failsafe-check whether a GUI would be supported.
            */
            if (!GraphicsEnvironment.isHeadless()) {
                mode = Mode.GUI
                return@run
            } else {
                mode = Mode.CLI
                return@run
            }
        }
    }

    /**
     * Whether [entry] is [mode]'s flag: a whole argument, its name preceded by exactly one or two dashes,
     * whichever of the two [Mode] declares. Every mode is matched this way.
     *
     * Never a substring test, because the arguments around a flag are paths and project links, and those
     * contain flags by accident — `inventory-helper` contains `-help`, `pack-cgen` contains `-cgen`.
     */
    private fun isFlag(entry: String, mode: Mode): Boolean {
        val name = when {
            entry.startsWith("--") -> entry.substring(2)
            entry.startsWith("-") -> entry.substring(1)
            else -> return false
        }
        return !name.startsWith("-") && name == mode.argument().trimStart('-')
    }

    /**
     * The argument following [mode]'s flag in [args], or `null` when the flag is absent or is the last word on
     * the commandline. Guarding the index is what stops a trailing flag aborting startup with an
     * IndexOutOfBoundsException before anything actionable is printed.
     */
    private fun valueAfter(args: List<String>, mode: Mode): String? {
        val valueIndex = args.indexOfFirst { isFlag(it, mode) } + 1
        if (valueIndex == 0 || valueIndex >= args.size) {
            return null
        }
        return args[valueIndex]
    }

    /**
     * Read the path following [mode]'s flag in [args] as a [File], or `null` when the flag is absent or is
     * the last word on the commandline.
     *
     * Records the path as given, without asking whether it exists: a run that knows *which* path it
     * was handed can say so, whereas discarding it leaves the caller with nothing to name.
     *
     * @author Griefed
     */
    private fun pathAfter(args: List<String>, mode: Mode): File? = valueAfter(args, mode)?.let { File(it) }

    /**
     * Read the value following the first present option-flag among [names] in [args], or `null` when
     * none of the flags occur with a following value. Used to parse the `-scan` sub-options.
     *
     * @author Griefed
     */
    private fun optionValue(args: List<String>, vararg names: String): String? {
        for (name in names) {
            val index = args.indexOf(name)
            if (index >= 0 && index + 1 < args.size) {
                return args[index + 1]
            }
        }
        return null
    }
}