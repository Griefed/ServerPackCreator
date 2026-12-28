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
package de.griefed.serverpackcreator.api.serverpack

import de.griefed.serverpackcreator.api.ApiProperties
import de.griefed.serverpackcreator.api.utilities.common.LineEnding
import de.griefed.serverpackcreator.api.utilities.common.Utilities
import de.griefed.serverpackcreator.api.utilities.common.deleteQuietly
import de.griefed.serverpackcreator.api.utilities.common.escapePath
import de.griefed.serverpackcreator.api.utilities.common.withLineEndings
import de.griefed.serverpackcreator.api.utilities.common.writeTextAtomically
import de.griefed.serverpackcreator.api.versionmeta.VersionMeta
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ExcludeFileFilter
import net.lingala.zip4j.model.ZipParameters
import org.apache.logging.log4j.kotlin.cachedLoggerOf
import java.awt.Image
import java.awt.image.BufferedImage
import java.io.File
import java.io.IOException
import java.net.MalformedURLException
import java.util.*
import javax.imageio.ImageIO

/**
 * Provisioner for everything a server pack needs besides the modpack-files themselves: the server-icon,
 * server.properties, start-scripts with variables.txt and HOW-TO-RUN.md, the ZIP-archive, the improved
 * Fabric-launcher, installer-availability checks and pre-/post-install cleanups. ServerPackHandler remains the
 * facade through which consumers access these operations.
 */
class ServerPackProvisioner(
    private val apiProperties: ApiProperties,
    private val versionMeta: VersionMeta,
    private val utilities: Utilities
) {
    private val log by lazy { cachedLoggerOf(this.javaClass) }

    /**
     * The two run-files whose names are fixed, rather than derived from a template key.
     *
     * The start- and Java-scripts are named after the templates registered for them, so their names
     * come from those maps; these two have no template to be named after and would otherwise be
     * string literals at each use. Both are read from here by [serverRunFileNames] — which the manifest
     * and the ZIP exclusion consume — and by the preserve-or-write decision below, so a protected
     * `variables.txt` is recognised as the same file the manifest recorded.
     */
    companion object {
        /** Name of the file holding the values the start-scripts read their settings from. */
        const val VARIABLES_NAME = "variables.txt"

        /** Name of the operator-facing instructions written beside the start-scripts. */
        const val HOW_TO_RUN_NAME = "HOW-TO-RUN.md"

        /**
         * The file-extensions whose reader wants CRLF. Everything else a server pack carries is written LF.
         *
         * `cmd` is listed although nothing here generates one: the extension is `bat`'s synonym, run by the
         * same interpreter, and a template may be registered under either. See [LineEnding.CRLF] for what
         * cmd.exe does without the carriage returns.
         */
        private val CRLF_EXTENSIONS = setOf("bat", "cmd")
    }

    /**
     * The line ending [fileName] is written with, decided by its extension.
     *
     * Decided here rather than inherited from the template, because the templates are files an operator
     * may edit with any editor on any platform — so what arrives at generation says nothing about what
     * the generated file's reader needs.
     */
    private fun lineEndingFor(fileName: String): LineEnding =
        if (fileName.substringAfterLast('.', "").lowercase() in CRLF_EXTENSIONS) {
            LineEnding.CRLF
        } else {
            LineEnding.LF
        }

    /**
     * The `variables.txt` content for a generated server pack, still carrying its `SPC_..._SPC` placeholders.
     *
     * Read from the shipped template in SPC's `server_files`-directory ([ApiProperties.defaultVariablesTemplate]) so
     * the operator-facing text — the comments explaining every setting — can be corrected without rebuilding the API,
     * exactly like the start-script templates next to it. Falls back to the copy bundled in the jar when that file is
     * absent, which keeps the API usable before `ApiWrapper.setup()` has populated the home-directory.
     */
    val variables: String
        get() {
            val template = apiProperties.defaultVariablesTemplate
            if (template.isFile) {
                runCatching { return template.readText() }
                    .onFailure { log.error("Could not read ${template.absolutePath}; using the bundled template.", it) }
            }
            return bundledVariablesTemplate()
        }

    /**
     * The `variables.txt` template as shipped inside the jar. The last resort behind [variables]: without it a home
     * directory that has not been set up yet, or a template the user deleted mid-run, would silently produce a server
     * pack with no `variables.txt` at all.
     */
    private fun bundledVariablesTemplate(): String =
        javaClass.getResourceAsStream("/de/griefed/resources/server_files/variables.txt")
            ?.bufferedReader()?.use { it.readText() }
            ?: throw IllegalStateException("variables.txt is missing from the ServerPackCreator jar.")
    private val howToStartTheServer = """
        # How To Start / Run The Server
        
        If your `variables.txt` has `JAVA=java` set, then a suitable Java version for your Minecraft server will
        be installed automatically.
        
        Forge and NeoForge 1.17 and up will create run.xx-scripts due to the ServerStarterJar being used to install
        and run the server. It is safe to ignore these and continue using the start.xx-scripts.
        Deleting the run.xx-scripts will result in the server being installed again by the ServerStarterJar. More about
        the ServerStarterJar at https://github.com/neoforged/ServerStarterJar
        
        ## Linux
        
        Run `.\start.sh` or `bash start.sh` to start the server.
        
        ## Windows
        
        Run `start.bat`.
        Do **not** delete the PowerShell (ps1) files!
        
        ### Convenience
        
        You may run `start.ps1` from a console-window manually, but using the Batch-script is recommended.
        Running PowerShell-scripts requires changing the ExecutionPolicy of your Windows-system. The Batch-script
        can bypass this for the start-script.
        
        TL;DR: start.bat better than start.ps1
        
        ## MacOS
        
        Run `.\start.sh` or `bash start.sh` to start the server.
        
        # Issues with this server pack
        
        If you downloaded this server pack from the internet and you run into issues with this server pack, then please
        contact the creators of the server pack about your issue(s).
        
        If you've created this server pack yourself and you run into issues, feel free to contact the developers of
        ServerPackCreator for support.
    """.trimIndent()


    /**
     * Download and provide the improved Fabric Server Launcher, if it is available for the given
     * Minecraft and Fabric version.
     *
     * [minecraftVersion] — The Minecraft version the modpack uses and the Fabric Server Launcher should be
     * downloaded for. [fabricVersion] — The modloader version the modpack uses and the Fabric Server Launcher
     * should be downloaded for. [destination] — The destination of the server pack.
     *
     * @author Griefed
     */
    fun getImprovedFabricLauncher(minecraftVersion: String, fabricVersion: String, destination: String) {
        val fileDestination = File(destination, "fabric-server-launcher.jar")
        if (versionMeta.fabric.launcherFor(minecraftVersion, fabricVersion).isPresent) {
            versionMeta.fabric.launcherFor(minecraftVersion, fabricVersion).get().copyTo(fileDestination)
            log.info("Successfully provided improved Fabric Server Launcher.")
            val text = """
                |If you are using this server pack on a managed server, meaning you can not execute scripts, please use the fabric-server-launcher.jar instead of the fabric-server-launch.jar. Note the extra "er" at the end of "launcher".
                |This is the improved Fabric Server Launcher, which will take care of downloading and installing the Minecraft server and any and all libraries needed for running the Fabric server.
                |
                |The downside of this method is the occasional incompatibility of mods with the Fabric version, as the new Fabric Server Launcher always uses the latest available Fabric version.
                |If a mod is incompatible with said latest Fabric version, contact the mod-author and ask them to remedy the situation.
                |The official Fabric Discord had the following to add to this:
                |    Fabric loader however is cross version, so unless there is a mod incompatibility (which usually involves the mod being broken / using non-api internals)
                |    there is no good reason to use anything but the latest. I.e. the latest loader on any Minecraft version works with the new server launcher.
            """.trimMargin()
            File(destination, "SERVER_PACK_INFO.txt").writeText(text)
        }
    }


    /**
     * Copies the server-icon.png into server pack. The sever-icon is automatically scaled to a
     * resolution of 64x64 pixels.
     *
     * [destination] — The destination where the icon should be copied to. [pathToServerIcon] — The path to the
     * custom server-icon.
     *
     * @author Griefed
     */
    fun copyIcon(destination: String, pathToServerIcon: String) {
        log.info("Copying server-icon.png...")
        val customIcon = File(destination, apiProperties.defaultServerIcon.name)
        // Empty first: Java 25 reads an empty path as the working directory, which exists.
        if (pathToServerIcon.isEmpty()) {
            log.info("No custom icon specified or the file doesn't exist.")
            apiProperties.defaultServerIcon.copyTo(customIcon, true)
        } else if (File(pathToServerIcon).exists()) {
            try {
                val originalImage: BufferedImage = ImageIO.read(File(pathToServerIcon))
                if (originalImage.height == 64 && originalImage.width == 64) {
                    try {
                        File(pathToServerIcon).copyTo(customIcon, true)
                    } catch (e: IOException) {
                        log.error("An error occurred trying to copy the server-icon.", e)
                    }
                } else {
                    val scaledImage: Image = originalImage.getScaledInstance(64, 64, Image.SCALE_SMOOTH)
                    val outputImage = BufferedImage(
                        scaledImage.getWidth(null), scaledImage.getHeight(null), BufferedImage.TYPE_INT_ARGB
                    )
                    outputImage.graphics.drawImage(scaledImage, 0, 0, null)
                    try {
                        ImageIO.write(outputImage, "png", customIcon)
                    } catch (ex: IOException) {
                        log.error("Error scaling image.", ex)
                    }
                }
            } catch (ex: Exception) {
                log.error("Error reading server-icon image.", ex)
            }
        } else {
            log.error("The specified server-icon does not exist: $pathToServerIcon")
        }
    }


    /**
     * Copies the server.properties into server pack.
     *
     * [destination] — The destination where the properties should be copied to. [pathToServerProperties] — The
     * path to the custom server.properties.
     *
     * @author Griefed
     */
    fun copyProperties(destination: String, pathToServerProperties: String) {
        log.info("Copying server.properties...")
        val customProperties = File(destination, apiProperties.defaultServerProperties.name)
        // Empty first: Java 25 reads an empty path as the working directory, which exists.
        if (pathToServerProperties.isEmpty()) {
            log.info("No custom properties specified or the file doesn't exist.")
            apiProperties.defaultServerProperties.copyTo(customProperties, true)
        } else if (File(pathToServerProperties).exists()) {
            File(pathToServerProperties).copyTo(customProperties, true)
        } else {
            log.error("The specified server.properties does not exist: $pathToServerProperties")
        }
    }


    /**
     * Create start-scripts for the generated server pack using the templates the user has defined for
     * their instance of ServerPackCreator.
     *
     * @author Griefed
     */
    @JvmOverloads
    fun createServerRunFiles(
        /** Key-value pairs to replace in the script. A given key in the script is replaced with its value. */
        scriptSettings: HashMap<String, String>,
        /** The destination where the scripts should be created in. */
        destination: String,
        /**
         * Whether the start scripts should be created for a locally usable server pack. Use `false` if the
         * start scripts should be created for a server pack about to be zipped.
         */
        isLocal: Boolean,
        preserve: (String) -> Boolean = { false }
    ) {
        var script: File
        var content: String
        var name: String
        val scripts = mutableListOf<File>()
        for ((key, value) in apiProperties.startScriptTemplates) {
            name = startScriptName(key)
            if (preserve(name)) {
                log.info("Keeping the existing $name; it is protected from being overwritten.")
                continue
            }
            try {
                script = File(destination, name)
                content = replacePlaceholders(isLocal, File(value).readText(), scriptSettings)
                    .withLineEndings(lineEndingFor(name))
                if (script.exists()) {
                    script.setWritable(true)
                }
                script.writeTextAtomically(content)
                scripts.add(script)
            } catch (ex: Exception) {
                log.error("$key-File not accessible: $value.", ex)
            }
        }

        for ((key, value) in apiProperties.javaScriptTemplates) {
            name = javaScriptName(key)
            if (preserve(name)) {
                log.info("Keeping the existing $name; it is protected from being overwritten.")
                continue
            }
            try {
                script = File(destination, name)
                content = replacePlaceholders(isLocal, File(value).readText(), scriptSettings)
                    .withLineEndings(lineEndingFor(name))
                if (script.exists()) {
                    script.setWritable(true)
                }
                script.writeTextAtomically(content)
                scripts.add(script)
            } catch (ex: Exception) {
                log.error("$key-File not accessible: $value.", ex)
            }
        }
        for (scriptFile in scripts) {
            scriptFile.setExecutable(true)
            scriptFile.setReadable(true)
            scriptFile.setWritable(false)
        }

        if (preserve(VARIABLES_NAME)) {
            log.info("Keeping the existing $VARIABLES_NAME; it is protected from being overwritten.")
        } else try {
            val destinationVariables = File(destination, VARIABLES_NAME)
            var variablesContent = variables
            variablesContent = replacePlaceholders(isLocal, variablesContent, scriptSettings)
            for ((key, value) in scriptSettings) {
                if (key.startsWith("CUSTOM_") && key.endsWith("_CUSTOM")) {
                    val varKey = key.replace("CUSTOM_","").replace("_CUSTOM","")
                    variablesContent += "\n$varKey=$value"
                }
            }
            if (destinationVariables.exists()) {
                destinationVariables.setWritable(true)
            }
            destinationVariables.writeTextAtomically(variablesContent.withLineEndings(lineEndingFor(VARIABLES_NAME)))
            destinationVariables.setReadable(true)
            destinationVariables.setWritable(true)
            destinationVariables.setExecutable(false)
        } catch (ex: Exception) {
            log.error("File not accessible: ${File(destination, VARIABLES_NAME)}.", ex)
        }

        if (preserve(HOW_TO_RUN_NAME)) {
            log.info("Keeping the existing $HOW_TO_RUN_NAME; it is protected from being overwritten.")
        } else try {
            val howToStartTheScriptReadme = File(destination, HOW_TO_RUN_NAME)
            if (howToStartTheScriptReadme.exists()) {
                howToStartTheScriptReadme.setWritable(true)
            }
            howToStartTheScriptReadme.writeTextAtomically(
                howToStartTheServer.withLineEndings(lineEndingFor(HOW_TO_RUN_NAME))
            )
            howToStartTheScriptReadme.setExecutable(false)
            howToStartTheScriptReadme.setReadable(true)
            howToStartTheScriptReadme.setWritable(false)
        } catch (ex: Exception) {
            log.error("File not accessible: ${File(destination, HOW_TO_RUN_NAME)}.", ex)
        }
    }

    /**
     * Every file [createServerRunFiles] writes, by name, relative to the server pack. Read by the
     * manifest so its record of the pack covers the run-files too, and derived from the very
     * template-maps the creation iterates, so the two cannot end up listing different things.
     */
    val serverRunFileNames: List<String>
        get() = buildList {
            apiProperties.startScriptTemplates.keys.mapTo(this) { startScriptName(it) }
            apiProperties.javaScriptTemplates.keys.mapTo(this) { javaScriptName(it) }
            add(VARIABLES_NAME)
            add(HOW_TO_RUN_NAME)
        }

    /** The start-script for the template registered under [key], e.g. `sh` becomes `start.sh`. */
    private fun startScriptName(key: String) = "start.$key"

    /** The Java-installer script for the template registered under [key], e.g. `install_java.sh`. */
    private fun javaScriptName(key: String) = "install_java.$key"


    /**
     * Creates a ZIP-archive of specified directory. Depending on the property `de.griefed.serverpackcreator.serverpack.zip.exclude.enabled`,
     * files will be excluded. To customize the files which will be excluded, the property `de.griefed.serverpackcreator.serverpack.zip.exclude`
     * must be configured accordingly. The created ZIP-archive will be stored alongside the specified
     * destination, with `_server_pack.zip` appended to its name.
     *
     * @author Griefed
     */
    @JvmOverloads
    fun zipBuilder(
        /**
         * Determines the name of the Minecraft server JAR to exclude from the ZIP-archive if the modloader is
         * Forge.
         */
        minecraftVersion: String,
        /** The destination where the ZIP-archive should be created in. */
        destination: String,
        /** The modloader the modpack and server pack use. */
        modloader: String,
        /** The modloader version the modpack and server pack use. */
        modloaderVersion: String,
        /**
         * Answers, for a file in the server pack, whether it must stay out of the archive regardless of the
         * configured exclusions. Used by an update to keep a running server's world and player-data out of
         * something meant to be shared; defaults to excluding nothing.
         */
        isExcluded: (File) -> Boolean = { false }
    ) : Optional<File> {
        log.info("Creating zip archive of serverpack...")
        val zipParameters = ZipParameters()
        var zip: ZipFile? = null
        val filesToExclude: MutableList<File> = ArrayList(100)
        if (apiProperties.isZipFileExclusionEnabled) {
            for (entry in apiProperties.zipArchiveExclusions) {
                filesToExclude.add(
                    File(
                        destination,
                        entry.replace("MINECRAFT_VERSION", minecraftVersion).replace("MODLOADER", modloader)
                            .replace("MODLOADER_VERSION", modloaderVersion)
                    )
                )
            }
        } else {
            log.info("File exclusion from ZIP-archives deactivated.")
        }
        // Always installed: the configured exclusions are a preference, but [isExcluded] keeps files
        // a running server owns out of an archive meant to be handed to other people.
        zipParameters.excludeFileFilter = ExcludeFileFilter { candidate: File ->
            filesToExclude.contains(candidate) || isExcluded(candidate)
        }
        val comment = ("Server pack made with ServerPackCreator ${apiProperties.apiVersion} by Griefed.")
        zipParameters.isIncludeRootFolder = false
        zipParameters.fileComment = comment
        try {
            zip = ZipFile("${destination}_server_pack.zip")
            zip.use {
                it.addFolder(File(destination), zipParameters)
                it.comment = comment
            }
        } catch (ex: IOException) {
            log.error("There was an error during zip creation.", ex)
        }
        log.info("Finished creation of zip archive.")
        return Optional.ofNullable(zip?.file)
    }


    /**
     * Delete files and folders from previous installations to prevent errors during server installation due to already
     * existing files.
     *
     * [destination] — The folder in which to perform the cleanup operations.
     *
     * @author Griefed
     */
    @Suppress("unused")
    fun preInstallationCleanup(destination: String) {
        log.info("Pre server installation cleanup.")
        for (entry in apiProperties.preInstallCleanupFiles) {
            val fileToDelete = cleanupTarget(destination, entry) ?: continue
            if (fileToDelete.deleteQuietly()) {
                log.info("Deleted $fileToDelete")
            }
        }
    }


    /**
     * Check whether the installer for the given combination of Minecraft version, modloader and
     * modloader version is available/reachable.
     *
     * Returns `true` if the installer can be downloaded.
     *
     * @author Griefed
     */
    fun serverDownloadable(mcVersion: String, modloader: String, modloaderVersion: String) = when (modloader) {
        "Fabric" -> utilities.webUtilities.isReachable(versionMeta.fabric.releaseInstallerUrl())

        "Forge" -> {
            val instance = versionMeta.forge.getForgeInstance(mcVersion, modloaderVersion)
            instance.isPresent && utilities.webUtilities.isReachable(instance.get().installerUrl)
        }

        "Quilt" -> utilities.webUtilities.isReachable(versionMeta.quilt.releaseInstallerUrl())

        "LegacyFabric" -> {
            try {
                utilities.webUtilities.isReachable(versionMeta.legacyFabric.releaseInstallerUrl())
            } catch (_: MalformedURLException) {
                // No valid release-installer URL could be built -> treat the installer as
                // not downloadable.
                false
            }
        }

        "NeoForge" -> {
            val instance = versionMeta.neoForge.getNeoForgeInstance(mcVersion,modloaderVersion)
            instance.isPresent && utilities.webUtilities.isReachable(instance.get().installerUrl)
        }

        else -> false
    }


    /**
     * Cleans up the server_pack directory by deleting left-over files from modloader installations
     * and version checking.
     *
     * [destination] — The destination where we should clean up in.
     *
     * @author Griefed
     */
    @Suppress("unused")
    fun postInstallCleanup(destination: String) {
        log.info("Cleanup after modloader server installation.")
        for (entry in apiProperties.postInstallCleanupFiles) {
            val fileToDelete = cleanupTarget(destination, entry) ?: continue
            if (fileToDelete.deleteQuietly()) {
                log.info("  Deleted $fileToDelete")
            }
        }
    }

    /**
     * The file a cleanup [entry] names inside [destination], or `null` when it names the server pack itself or
     * anything outside it. Cleanup deletes directories recursively, so a blank entry (`File(destination, "")` is
     * the destination), `..`, or a link leading out would otherwise delete the whole pack or files beyond it.
     * Compared canonically, so links are resolved before the check.
     */
    private fun cleanupTarget(destination: String, entry: String): File? {
        val root = File(destination).canonicalFile
        val target = File(root, entry).canonicalFile
        if (target != root && target.toPath().startsWith(root.toPath())) {
            return target
        }
        log.warn("Ignoring cleanup entry '$entry': it names the server pack itself or a path outside it.")
        return null
    }


    /**
     * Replace placeholders for script settings in the given [content] with their respective values, both provided via the
     * HashMap [scriptSettings].
     *
     * [isLocal] — Whether the start scripts should be created for a locally usable server pack. Use false if the
     * start scripts should be created for a server pack about to be zipped.
     *
     * @author Griefed
     */
    fun replacePlaceholders(isLocal: Boolean, content: String, scriptSettings: HashMap<String, String>): String {
        var result = content
        for ((key, value) in scriptSettings) {
            result = if (isLocal && key == "SPC_JAVA_SPC") {
                result.replace(key, value.escapePath())
            } else if (!isLocal && key == "SPC_JAVA_SPC") {
                result.replace(key, "java")
            } else if (!isLocal && key == "SPC_RESTART_SPC") {
                result.replace(key, "true")
            } else {
                result.replace(key, value)
            }
        }
        return result
    }
}
