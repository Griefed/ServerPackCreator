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
package de.griefed.serverpackcreator.api.config

import Translations
import com.fasterxml.jackson.databind.JsonNode
import de.griefed.serverpackcreator.api.ApiProperties
import de.griefed.serverpackcreator.api.utilities.common.Utilities
import org.apache.logging.log4j.kotlin.cachedLoggerOf
import java.io.File
import java.io.IOException
import java.net.MalformedURLException
import java.net.URI
import java.net.URISyntaxException
import java.util.*

/**
 * Parser deriving PackConfig-values from the manifests of various launchers: CurseForge (manifest.json,
 * minecraftinstance.json), Modrinth (modrinth.index.json), ATLauncher (instance.json), GDLauncher
 * (config.json, instance.json) and MultiMC/Prism (mmc-pack.json, instance.cfg), plus the manifest.json ServerPackCreator
 * writes into a server pack, including modloader-name normalization. ConfigurationHandler remains the facade through which consumers access these parsers.
 */
class ModpackManifestParser(
    private val apiProperties: ApiProperties,
    private val utilities: Utilities
) {
    private val log by lazy { cachedLoggerOf(this.javaClass) }
    private val forge = SupportedModloaders.forge
    private val neoForge = SupportedModloaders.neoForge
    private val fabric = SupportedModloaders.fabric
    private val quilt = SupportedModloaders.quilt
    private val legacyFabric = SupportedModloaders.legacyFabric

    /**
     * Every launcher-manifest [checkManifests] looks for, whether or not the file exists.
     *
     * Ordered as [checkManifests] consults them — most-specific launcher first — with one wrinkle worth
     * knowing: the last entry, MultiMC/Prism's `instance.cfg`, is read *inside* the `mmc-pack.json`
     * branch rather than being a candidate in its own right, so it is listed last but never selects a
     * launcher by itself.
     *
     * The single source of truth for "which files define this modpack". [checkManifests] builds its own
     * candidates from this, so a caller wanting to know whether a modpack's manifests have *changed* —
     * the GUI's editor does, to avoid re-parsing a multi-megabyte `minecraftinstance.json` on every
     * keystroke-pause — can ask instead of duplicating the list and drifting from it.
     *
     * [destination] — The directory the modpack lives in. [parentIsInstanceFolder] — Whether that directory sits
     * inside a launcher instance, whose `instance.json`, `mmc-pack.json` and `instance.cfg` its parent holds. A
     * directory an archive was extracted into is not: its parent is shared by every extraction.
     */
    fun manifestCandidates(destination: String, parentIsInstanceFolder: Boolean): List<File> {
        val own = listOf(
            File(destination, "minecraftinstance.json"),
            File(destination, "manifest.json"),
            File(destination, "modrinth.index.json"),
            File(destination, "instance.json")
        )
        if (!parentIsInstanceFolder) {
            return own
        }
        val parent = File(destination).absoluteFile.parentFile ?: return own
        return own + listOf(File(parent, "instance.json"), File(parent, "mmc-pack.json"), File(parent, "instance.cfg"))
    }

    /** [manifestCandidates], with [parentIsInstanceFolder] deciding whether [destination]'s parent is an instance. */
    fun manifestCandidates(destination: String): List<File> =
        manifestCandidates(destination, parentIsInstanceFolder(destination))

    /**
     * [checkManifests], with [parentIsInstanceFolder] deciding whether [destination]'s parent is an instance.
     *
     * @author Griefed
     */
    fun checkManifests(destination: String, packConfig: PackConfig, configCheck: ConfigCheck = ConfigCheck()): String? =
        checkManifests(destination, packConfig, configCheck, parentIsInstanceFolder(destination))

    /**
     * Whether [destination]'s parent can be a launcher instance: any directory but SPC's modpacks directory, into which
     * every archive is extracted, so that a manifest there belongs to no modpack in particular.
     */
    fun parentIsInstanceFolder(destination: String): Boolean =
        File(destination).absoluteFile.parentFile?.canonicalFile != apiProperties.modpacksDirectory.canonicalFile

    /**
     * Check whether various manifests from various launchers exist and use them to update our
     * ConfigurationModel and pack name. Only the files [manifestCandidates] names for [parentIsInstanceFolder] are
     * read.
     *
     * [configCheck] — Collection of encountered errors, if any, for convenient result-checks. Returns the name of
     * the modpack currently being checked. `null` if the name could not be acquired.
     *
     * @author Griefed
     */
    fun checkManifests(
        destination: String,
        packConfig: PackConfig,
        configCheck: ConfigCheck,
        parentIsInstanceFolder: Boolean
    ): String? {
        var packName: String? = null
        val candidates = manifestCandidates(destination, parentIsInstanceFolder)
        val parent = File(destination).absoluteFile.parentFile
        val curseMinecraftInstance = presentCandidate(candidates, File(destination), "minecraftinstance.json")
        val curseManifest = presentCandidate(candidates, File(destination), "manifest.json")
        val modrinthIndex = presentCandidate(candidates, File(destination), "modrinth.index.json")
        val atLauncherInstance = presentCandidate(candidates, File(destination), "instance.json")
        val gdLauncherInstance = presentCandidate(candidates, parent, "instance.json")
        val mmcPrismPack = presentCandidate(candidates, parent, "mmc-pack.json")
        val mmcPrismInstance = presentCandidate(candidates, parent, "instance.cfg")
        when {
            curseMinecraftInstance != null -> {
                // Check minecraftinstance.json usually created by Overwolf's CurseForge launcher.
                // Check misc/curseforge/minecraftinstance.json in the repo
                try {
                    updateConfigModelFromMinecraftInstance(packConfig, curseMinecraftInstance)
                    packName = if (packConfig.name != null) {
                        packConfig.name!!
                    } else {
                        updatePackName(packConfig, "name")
                    }
                } catch (ex: IOException) {
                    log.error("Error parsing minecraftinstance.json from ZIP-file.", ex)
                    configCheck.modpackErrors.add(Translations.configuration_log_error_zip_instance.toString())
                }
            }

            curseManifest != null && isServerPackManifest(curseManifest) -> {
                // A server pack ServerPackCreator generated, uploaded or selected as a modpack.
                try {
                    updateConfigModelFromServerPackManifest(packConfig, curseManifest)
                } catch (ex: IOException) {
                    log.error("Error parsing ServerPackCreator's manifest.json from ZIP-file.", ex)
                    configCheck.modpackErrors.add(Translations.configuration_log_error_zip_manifest.toString())
                }
            }

            curseManifest != null && isCurseManifest(curseManifest) -> {
                // Check manifest.json usually created by Overwolf's CurseForge launcher.
                // Check misc/curseforge/manifest.json in the repo
                try {
                    updateConfigModelFromCurseManifest(packConfig, curseManifest)
                    packName = updatePackName(packConfig, "name")
                } catch (ex: IOException) {
                    log.error("Error parsing CurseForge manifest.json from ZIP-file.", ex)
                    configCheck.modpackErrors.add(Translations.configuration_log_error_zip_manifest.toString())
                }
            }

            modrinthIndex != null -> {
                // Check modrinth.index.json, carried by a .mrpack and kept by launchers that install one.
                try {
                    updateConfigModelFromModrinthManifest(packConfig, modrinthIndex)
                    packName = updatePackName(packConfig, "name")
                } catch (ex: IOException) {
                    log.error("Error parsing modrinth.index.json from ZIP-file.", ex)
                    configCheck.modpackErrors.add(Translations.configuration_log_error_zip_modrinth.toString())
                }
            }

            atLauncherInstance != null -> {
                // Check instance.json usually created by ATLauncher
                // Check misc/atlauncher/instance.json in the repo
                try {
                    updateConfigModelFromATLauncherInstance(packConfig, atLauncherInstance)
                    packName = updatePackName(packConfig, "launcher", "name")
                } catch (ex: IOException) {
                    log.error("Error parsing config.json from ZIP-file.", ex)
                    configCheck.modpackErrors.add(Translations.configuration_log_error_zip_config.toString())
                }
            }


            gdLauncherInstance != null -> {
                // Check the instance.json usually created by new versions of GDLauncher, in the parent folder.
                try {
                    updateConfigModelFromGDInstanceJson(packConfig, gdLauncherInstance)
                    packName = updatePackName(packConfig, "loader", "sourceName")
                } catch (ex: IOException) {
                    log.error("Error parsing config.json from ZIP-file.", ex)
                    configCheck.modpackErrors.add(Translations.configuration_log_error_zip_config.toString())
                }
            }

            mmcPrismPack != null -> {
                // Check mmc-pack.json usually created by MultiMC or Prism Launcher
                try {
                    updateConfigModelFromMMCPack(packConfig, mmcPrismPack)
                } catch (ex: IOException) {
                    log.error("Error parsing mmc-pack.json from ZIP-file.", ex)
                    configCheck.modpackErrors.add(Translations.configuration_log_error_zip_mmcpack.toString())
                }
                try {
                    if (mmcPrismInstance != null) {
                        packName = updateDestinationFromInstanceCfg(mmcPrismInstance)
                        packConfig.name = packName
                    }
                } catch (ex: IOException) {
                    log.error("Couldn't read instance.cfg.", ex)
                }
            }
        }
        return packName
    }

    /**
     * The candidate in [candidates] named [name] in [directory], or `null` when the list does not offer it, when
     * [directory] is none — a destination without a parent has no parent candidates — or when the file is absent.
     */
    private fun presentCandidate(candidates: List<File>, directory: File?, name: String): File? =
        directory?.let { dir -> candidates.firstOrNull { it == File(dir, name) && it.exists() } }

    /**
     * **`manifest.json`**
     *
     * Update the given ConfigurationModel with values gathered from the downloaded CurseForge
     * modpack. A manifest.json-file is usually created when a modpack is exported through launchers
     * like Overwolf's CurseForge or GDLauncher.
     *
     * [packConfig] — An instance containing a configuration for a modpack from which to create a server pack.
     * [manifest] — The CurseForge manifest.json-file of the modpack to read.
     *
     * @author Griefed
     */
    @Throws(IOException::class)
    fun updateConfigModelFromCurseManifest(packConfig: PackConfig, manifest: File) {
        val json = utilities.jsonUtilities.getJson(manifest)
        packConfig.modpackJson = json
        val minecraft = json.get("minecraft")
            ?: throw IOException("$manifest has no `minecraft` object, so it is not a CurseForge manifest.")
        val id = minecraft.path("modLoaders").path(0).path("id").textValue()
            ?: throw IOException("$manifest names no modloader in `minecraft.modLoaders[0].id`.")
        val modloaderAndVersion = id.split("-")
        if (modloaderAndVersion.size < 2) {
            throw IOException("$manifest names modloader `$id`, which is not of the form <loader>-<version>.")
        }
        packConfig.minecraftVersion = minecraft.path("version").asText()
        packConfig.modloader = modloaderAndVersion[0]
        packConfig.modloaderVersion = modloaderAndVersion[1]
        packConfig.name = json.path("name").textValue()
    }

    /**
     * **`manifest.json`, as ServerPackCreator writes it**
     *
     * Update the given ConfigurationModel from the manifest of a server pack ServerPackCreator generated, so a
     * server pack used as a modpack keeps its Minecraft version and modloader. See
     * [de.griefed.serverpackcreator.api.serverpack.ServerPackManifest] for the format.
     *
     * [packConfig] — An instance containing a configuration for a modpack from which to create a server pack.
     * [manifest] — The server pack's manifest.json-file.
     */
    @Throws(IOException::class)
    fun updateConfigModelFromServerPackManifest(packConfig: PackConfig, manifest: File) {
        val json = utilities.jsonUtilities.getJson(manifest)
        packConfig.modpackJson = json
        packConfig.minecraftVersion = json.path("minecraftVersion").asText()
        packConfig.modloader = json.path("modloader").asText()
        packConfig.modloaderVersion = json.path("modloaderVersion").asText()
    }

    /**
     * Whether [manifest] is the one ServerPackCreator writes into a server pack, recognised by its
     * `serverPackCreatorVersion` field. An unreadable file is not.
     */
    fun isServerPackManifest(manifest: File) = manifestFieldPresent(manifest, "serverPackCreatorVersion") == true

    /**
     * Whether [manifest] should be read as CurseForge's `manifest.json`: it has a `minecraft` object, or it cannot
     * be parsed at all, in which case [updateConfigModelFromCurseManifest] reports it as a broken manifest. Any
     * other `manifest.json` belongs to some other tool and is skipped, so the remaining launcher manifests are
     * still consulted.
     */
    fun isCurseManifest(manifest: File) = manifestFieldPresent(manifest, "minecraft") != false

    /** Whether [field] is present at the top level of [manifest], or `null` if the file cannot be parsed. */
    private fun manifestFieldPresent(manifest: File, field: String): Boolean? = try {
        utilities.jsonUtilities.getJson(manifest).has(field)
    } catch (ex: IOException) {
        null
    }

    /**
     * Acquire the modpacks name from the JSON previously acquired and stored in the
     * ConfigurationModel.
     *
     * [packConfig] — The ConfigurationModel containing the JsonNode from which to acquire the modpacks name.
     * [childNodes] — The child nodes, in order, which contain the requested packname. Returns the new name of the
     * modpack.
     *
     * @author Griefed
     */
    fun updatePackName(packConfig: PackConfig, vararg childNodes: String) = try {
        val modpackDir = apiProperties.modpacksDirectory.toString()
        val packName = packConfig.modpackJson?.let {
            utilities.jsonUtilities.getNestedText(
                it, *childNodes
            )
        }
        @Suppress("IfThenToElvis")
        if (packName != null) {
            packName
        } else {
            File(modpackDir).name
        }
    } catch (npe: NullPointerException) {
        null
    }

    /**
     * **`minecraftinstance.json`**
     *
     * Update the given ConfigurationModel with values gathered from the minecraftinstance.json of
     * the modpack. A minecraftinstance.json is usually created by Overwolf's CurseForge launcher.
     *
     * [packConfig] — An instance containing a configuration for a modpack from which to create a server pack.
     * [minecraftInstance] — The minecraftinstance.json-file of the modpack to read.
     *
     * @author Griefed
     */
    @Throws(IOException::class)
    fun updateConfigModelFromMinecraftInstance(packConfig: PackConfig, minecraftInstance: File) {
        packConfig.modpackJson = utilities.jsonUtilities.getJson(minecraftInstance)
        val json = packConfig.modpackJson!!
        val base = json.get("baseModLoader")
        val modloader = base.get("name").asText().split("-")[0]
        packConfig.modloader = getModLoaderCase(modloader)
        //even Fabric, Quilt, and NeoForge have the modloader version under this JSON tag
        packConfig.modloaderVersion = base.get("forgeVersion").asText()
        packConfig.minecraftVersion = base.get("minecraftVersion").asText()
        packConfig.modpackIconUrl = nestedTextOrNull(json, "installedModpack", "thumbnailUrl")
        packConfig.name = packConfig.modpackJson!!.get("name").asText()
        packConfig.projectID = packConfig.modpackJson!!.get("projectID").asText()
        packConfig.versionID = packConfig.modpackJson!!.get("fileID").asText()
        packConfig.source = ModpackSource.CURSEFORGE
    }

    /**
     * **`modrinth.index.json`**
     *
     * Update the given ConfigurationModel with values gathered from a Modrinth `modrinth.index.json`-manifest.
     *
     * [packConfig] — The model to update. [manifest] — The manifest file.
     *
     * @author Griefed
     */
    @Throws(IOException::class)
    fun updateConfigModelFromModrinthManifest(packConfig: PackConfig, manifest: File) {
        packConfig.modpackJson = utilities.jsonUtilities.getJson(manifest)
        val dependencies = packConfig.modpackJson!!.get("dependencies")
        packConfig.minecraftVersion = dependencies.get("minecraft").asText()
        val iterator: Iterator<Map.Entry<String, JsonNode>> = dependencies.fields()
        while (iterator.hasNext()) {
            val (key, value) = iterator.next()
            when (key) {
                "fabric-loader" -> {
                    packConfig.modloader = "Fabric"
                    packConfig.modloaderVersion = value.asText()
                }

                "quilt-loader" -> {
                    packConfig.modloader = "Quilt"
                    packConfig.modloaderVersion = value.asText()
                }

                "forge" -> {
                    packConfig.modloader = "Forge"
                    packConfig.modloaderVersion = value.asText()
                }

                "neoforge" -> {
                    packConfig.modloader = "NeoForge"
                    packConfig.modloaderVersion = value.asText()
                }
            }
        }
    }

    /**
     * **`instance.json`**
     *
     * Update the given ConfigurationModel with values gathered from a ATLauncher manifest.
     *
     * [packConfig] — The model to update. [manifest] — The manifest file.
     *
     * @author Griefed
     */
    @Throws(IOException::class)
    fun updateConfigModelFromATLauncherInstance(packConfig: PackConfig, manifest: File) {
        packConfig.modpackJson = utilities.jsonUtilities.getJson(manifest)
        val json = packConfig.modpackJson!!
        packConfig.minecraftVersion = json.get("id").asText()
        val launcher = json.get("launcher")
        val loaderVersion = launcher.get("loaderVersion")
        packConfig.modloader = loaderVersion.get("type").asText()
        packConfig.modloaderVersion = loaderVersion.get("version").asText()
        packConfig.modpackIconUrl = nestedTextOrNull(json, "launcher", "curseForgeProject", "logo", "thumbnailUrl")
        packConfig.name = packConfig.modpackJson!!.get("launcher").get("name").asText()
        try {
            packConfig.projectID = packConfig.modpackJson!!.get("launcher").get("curseForgeProject").get("id").asText()
            packConfig.versionID = packConfig.modpackJson!!.get("curseForgeFile").get("id").asText()
            packConfig.source = ModpackSource.CURSEFORGE
        } catch (ex: Exception) {
            log.error("Error acquiring modpack-source details. Please report this to ServerPackCreator in GitHub.", ex)
        }
    }

    /**
     * Downloads the icon [PackConfig.modpackIconUrl] names into the icons directory, named after the modpack, and
     * points [PackConfig.serverIconPath] at it. `false`, changing nothing, when the manifest named no icon or no usable
     * name (absent, blank, or ending in a separator), named an icon that is not served over http or https, or the
     * download failed. Both the URL and the name come from the
     * manifest, so the icon's file keeps only the name's last part and lands in the icons directory whatever it holds.
     */
    fun downloadModpackIcon(packConfig: PackConfig): Boolean {
        val iconUrl = packConfig.modpackIconUrl ?: return false
        val iconFileName = File("${packConfig.name ?: return false}.png").name
        if (iconFileName.removeSuffix(".png").isBlank()) return false
        val icon = File(apiProperties.iconsDirectory.absolutePath, iconFileName)
        val downloaded = try {
            val uri = URI(iconUrl)
            if (uri.scheme?.lowercase() in setOf("http", "https")) {
                utilities.webUtilities.downloadFile(icon, uri.toURL())
            } else {
                log.warn("Not downloading the modpack icon $iconUrl: only http and https are fetched.")
                false
            }
        } catch (ex: URISyntaxException) {
            log.error("The modpack icon's URL $iconUrl is malformed.", ex)
            false
        } catch (ex: MalformedURLException) {
            log.error("The modpack icon's URL $iconUrl is malformed.", ex)
            false
        } catch (ex: IllegalArgumentException) {
            log.error("The modpack icon's URL $iconUrl is not absolute.", ex)
            false
        }
        if (downloaded) {
            packConfig.serverIconPath = icon.absolutePath
        }
        return downloaded
    }

    /** The text at [path] in [json], or `null` when the manifest has no element there. */
    private fun nestedTextOrNull(json: JsonNode, vararg path: String): String? = try {
        utilities.jsonUtilities.getNestedText(json, *path)
    } catch (_: NullPointerException) {
        // getNestedText reports an absent element this way; a manifest that names no icon is not an error.
        null
    }

    /**
     * **`config.json`**
     *
     * Update the given ConfigurationModel with values gathered from the modpacks config.json. A
     * config.json is usually created by GDLauncher.
     *
     * [packConfig] — An instance containing a configuration for a modpack from which to create a server pack.
     * [config] — The config.json-file of the modpack to read.
     *
     * @author Griefed
     */
    @Throws(IOException::class)
    fun updateConfigModelFromConfigJson(packConfig: PackConfig, config: File) {
        packConfig.modpackJson = utilities.jsonUtilities.getJson(config)
        val loader = packConfig.modpackJson!!.get("loader")
        packConfig.modloader = getModLoaderCase(loader.get("loaderType").asText())
        packConfig.minecraftVersion = loader.get("mcVersion").asText()
        packConfig.modloaderVersion =
            loader.get("loaderVersion").asText().replace("${packConfig.minecraftVersion}-", "")
    }

    /**
     * **`parentDirectory/instance.json`**
     *
     * Update the given PackConfig with values gathered from the modpacks instance.json. An
     * instance.json is usually created by GDLauncher and located in the modpacks parent directory of the data-directory.
     *
     * [packConfig] — An instance containing a configuration for a modpack from which to create a server pack.
     * [instance] — The instance.json-file of the modpack to read.
     */
    @Throws(IOException::class)
    fun updateConfigModelFromGDInstanceJson(packConfig: PackConfig, instance: File) {
        packConfig.modpackJson = utilities.jsonUtilities.getJson(instance)
        val version = packConfig.modpackJson!!.get("game_configuration").get("version")
        packConfig.modloader = version.get("modloaders")[0].get("type").asText()
        packConfig.minecraftVersion = version.get("release").asText()
        packConfig.modloaderVersion = version.get("modloaders")[0].get("version").asText().replace("${packConfig.minecraftVersion}-","")
        packConfig.name = packConfig.modpackJson!!.get("name").asText()
        packConfig.projectID = packConfig.modpackJson!!.get("modpack").get("project_id").asInt().toString()
        packConfig.versionID = packConfig.modpackJson!!.get("modpack").get("file_id").asInt().toString()
        val source = packConfig.modpackJson!!.get("modpack").get("platform").asText()
        packConfig.source = if (source == "Curseforge") {
            ModpackSource.CURSEFORGE
        } else {
            ModpackSource.MODRINTH
        }
    }

    /**
     * **`mmc-pack.json`**
     *
     * Update the given ConfigurationModel with values gathered from the modpacks mmc-pack.json. A
     * mmc-pack.json is usually created by the MultiMC launcher.
     *
     * [packConfig] — An instance containing a configuration for a modpack from which to create a server pack.
     * [mmcPack] — The config.json-file of the modpack to read.
     *
     * @author Griefed
     */
    @Throws(IOException::class)
    fun updateConfigModelFromMMCPack(packConfig: PackConfig, mmcPack: File) {
        packConfig.modpackJson = utilities.jsonUtilities.getJson(mmcPack)
        val components = packConfig.modpackJson!!.get("components")
        for (jsonNode in components) {
            val version = jsonNode.get("version").asText()
            when (jsonNode.get("uid").asText()) {
                "net.minecraft" -> packConfig.minecraftVersion = version
                "net.minecraftforge" -> {
                    packConfig.modloader = "Forge"
                    packConfig.modloaderVersion = version
                }

                "net.fabricmc.fabric-loader" -> {
                    packConfig.modloader = "Fabric"
                    packConfig.modloaderVersion = version
                }

                "org.quiltmc.quilt-loader" -> {
                    packConfig.modloader = "Quilt"
                    packConfig.modloaderVersion = version
                }

                "net.neoforged" -> {
                    packConfig.modloader = "NeoForge"
                    packConfig.modloaderVersion = version
                }
            }
        }
    }

    /**
     * **`instance.cfg`**
     *
     * Acquire the name of the modpack/instance of a MultiMC modpack from the modpacks
     * instance.cfg, which is usually created by the MultiMC launcher.
     *
     * [instanceCfg] — The config.json-file of the modpack to read.
     *
     * @author Griefed
     */
    @Throws(IOException::class)
    fun updateDestinationFromInstanceCfg(instanceCfg: File): String {
        var name: String
        instanceCfg.inputStream().use {
            val properties = Properties()
            properties.load(it)
            name = properties.getProperty("name", null)
        }
        return name
    }

    /**
     * Ensures the modloader is normalized to first letter upper case and rest lower case. Basically
     * allows the user to input Forge or Fabric in any combination of upper- and lowercase and
     * ServerPackCreator will still be able to work with the users input.
     *
     * [modloader] — Modloader String-representation to normalize. Returns a normalized String of the specified
     * modloader.
     *
     * @author Griefed
     */
    fun getModLoaderCase(modloader: String) = when {
        // Most specific names first: "neoforge" contains "forge" and "legacyfabric" contains
        // "fabric", so checking NeoForge before Forge and LegacyFabric before Fabric prevents
        // misdetection of the more specific loader as the generic one.
        modloader.lowercase().matches(neoForge) || modloader.lowercase().contains("neoforge") -> {
            "NeoForge"
        }
        modloader.lowercase().matches(forge) || modloader.lowercase().contains("forge") -> {
            "Forge"
        }
        modloader.lowercase().matches(legacyFabric) || modloader.lowercase().contains("legacyfabric") -> {
            "LegacyFabric"
        }
        modloader.lowercase().matches(fabric) || modloader.lowercase().contains("fabric") -> {
            "Fabric"
        }
        modloader.lowercase().matches(quilt) || modloader.lowercase().contains("quilt") -> {
            "Quilt"
        }
        else -> {
            log.warn { "No suitable modloader found. Defaulting to Forge." }
            "Forge"
        }
    }
}
