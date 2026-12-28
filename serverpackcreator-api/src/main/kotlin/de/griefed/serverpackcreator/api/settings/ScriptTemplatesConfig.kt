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
package de.griefed.serverpackcreator.api.settings

import de.griefed.serverpackcreator.api.PropertyStore
import org.apache.logging.log4j.kotlin.cachedLoggerOf
import java.io.File

/**
 * Settings-group for the start- and java-script-templates used during server pack generation: the per-type
 * template-maps stored under prefixed property-keys and their defaults inside the server_files-directory.
 * ApiProperties remains the facade through which consumers access these values.
 */
class ScriptTemplatesConfig(
    private val store: PropertyStore,
    private val paths: PathsConfig
) {
    private val log by lazy { cachedLoggerOf(this.javaClass) }

    /** Property keys for the start-script and Java-helper template paths. */

    companion object {
        /**
         * Property-key prefix under which the start-script templates are stored per script-type.
         */
        const val START_SCRIPT_TEMPLATES_PREFIX = "de.griefed.serverpackcreator.serverpack.script.template."

        /**
         * Property-key prefix under which the java-install-script templates are stored per
         * script-type.
         */
        const val JAVA_SCRIPT_TEMPLATES_PREFIX = "de.griefed.serverpackcreator.serverpack.java.template."

        /**
         * Property-key of the flat start-script template list used before 6.0.0. Only the migration that carries
         * it over to the per-type keys reads it.
         */
        const val LEGACY_SCRIPT_TEMPLATES_KEY = "de.griefed.serverpackcreator.serverpack.script.template"
    }

    /**
     * Default map of start-script templates: sh, ps1, bat and fish.
     */
    fun defaultStartScriptTemplates(): HashMap<String, String> {
        return hashMapOf(
            Pair("sh", File(paths.serverFilesDirectory.absolutePath, paths.defaultShellScriptTemplate.name).absolutePath),
            Pair("ps1", File(paths.serverFilesDirectory.absolutePath, paths.defaultPowerShellScriptTemplate.name).absolutePath),
            Pair("bat", File(paths.serverFilesDirectory.absolutePath, paths.defaultBatchScriptTemplate.name).absolutePath),
            Pair("fish", File(paths.serverFilesDirectory.absolutePath, paths.defaultFishScriptTemplate.name).absolutePath)
        )
    }

    /**
     * Start-script templates to use during server pack generation.
     * Each key represents a different template and script-type.
     */
    var startScriptTemplates: HashMap<String, String> = hashMapOf()
        get() {
            val templateProps = store.properties.keys
                .filter { entry -> (entry as String).startsWith(START_SCRIPT_TEMPLATES_PREFIX) }
                .map { entry -> entry as String }
            var type: String
            if (templateProps.isEmpty() || templateProps.any { entry ->
                    entry.replace(START_SCRIPT_TEMPLATES_PREFIX, "").isBlank()
                }) {
                log.warn("Found empty definitions for start script templates. Using defaults.")
                field = defaultStartScriptTemplates()
            } else {
                for (templateProp in templateProps) {
                    type = templateProp.replace(START_SCRIPT_TEMPLATES_PREFIX, "")
                    field[type] = File(store.properties[templateProp] as String).absolutePath
                }
            }
            if (field.isEmpty()) {
                log.error("No start script templates defined. Using defaults.")
                field = defaultStartScriptTemplates()
            }
            return field
        }
        set(map) {
            for ((key, value) in map) {
                store.define("$START_SCRIPT_TEMPLATES_PREFIX$key", value)
                log.info("Set $START_SCRIPT_TEMPLATES_PREFIX$key to $value")
            }
            field = map
        }

    /**
     * Default map of start-script templates: sh, ps1, bat.
     */
    fun defaultJavaScriptTemplates(): HashMap<String, String> {
        return hashMapOf(
            Pair("sh", File(paths.serverFilesDirectory.absolutePath, paths.defaultJavaShellScriptTemplate.name).absolutePath),
            Pair("fish", File(paths.serverFilesDirectory.absolutePath, paths.defaultJavaFishScriptTemplate.name).absolutePath),
            Pair("ps1", File(paths.serverFilesDirectory.absolutePath, paths.defaultJavaPowerShellScriptTemplate.name).absolutePath)
        )
    }

    /**
     * Start-script templates to use during server pack generation.
     * Each key represents a different template and script-type.
     */
    var javaScriptTemplates: HashMap<String, String> = hashMapOf()
        get() {
            val templateProps = store.properties.keys
                .filter { entry -> (entry as String).startsWith(JAVA_SCRIPT_TEMPLATES_PREFIX) }
                .map { entry -> entry as String }
            var type: String
            if (templateProps.isEmpty() || templateProps.any { entry ->
                    entry.replace(
                        JAVA_SCRIPT_TEMPLATES_PREFIX,
                        ""
                    ).isBlank()
                }) {
                log.warn("Found empty definitions for java script templates. Using defaults.")
                field = defaultJavaScriptTemplates()
            } else {
                for (templateProp in templateProps) {
                    type = templateProp.replace(JAVA_SCRIPT_TEMPLATES_PREFIX, "")
                    field[type] = File(store.properties[templateProp] as String).absolutePath
                }
            }
            if (field.isEmpty()) {
                log.error("No java script templates defined. Using defaults.")
                field = defaultJavaScriptTemplates()
            }
            return field
        }
        set(map) {
            for ((key, value) in map) {
                store.define("$JAVA_SCRIPT_TEMPLATES_PREFIX$key", value)
                log.info("Set $JAVA_SCRIPT_TEMPLATES_PREFIX$key to $value")
            }
            field = map
        }
}
