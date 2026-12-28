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
import de.griefed.serverpackcreator.api.utilities.common.FileType
import de.griefed.serverpackcreator.api.utilities.common.FileUtilities
import de.griefed.serverpackcreator.api.utilities.common.InvalidFileTypeException
import de.griefed.serverpackcreator.api.utilities.common.SystemUtilities
import org.apache.logging.log4j.kotlin.cachedLoggerOf
import java.io.File
import java.io.IOException
import java.util.*
import java.util.concurrent.TimeUnit

/**
 * Settings-group for Java-installations used by ServerPackCreator: the Java for
 * modloader-server installs with validation and system-fallback, the per-version java-paths
 * for script-variables, and the script-autoupdate flag. Extracted from ApiProperties (refactor
 * Phase 1b); ApiProperties remains the facade through which consumers access these values.
 */
class JavaConfig(private val store: PropertyStore) {
    private val log by lazy { cachedLoggerOf(this.javaClass) }
    private val checkedJavas = hashMapOf<String, Boolean>()

    /**
     * How long [testJava] waits for `<java> -version` to exit before rejecting the path. A real Java answers in
     * well under a second; the bound exists for an executable that never exits. Internal so a test can shorten it.
     */
    internal var probeTimeoutMillis: Long = 10_000

    /** Property keys for the Java paths and the auto-update toggle. */

    companion object {
        /**
         * Property-key holding the Java used for modloader-server installations.
         */
        const val JAVA_FOR_SERVER_INSTALL_KEY = "de.griefed.serverpackcreator.java"

        /**
         * Property-key prefix under which per-version java-paths are stored, suffixed with the
         * Java version-number.
         */
        const val SCRIPT_JAVA_PATHS_PREFIX = "de.griefed.serverpackcreator.script.java"

        /**
         * Property-key toggling automatic updates of the SPC_JAVA_SPC script-placeholder.
         */
        const val SCRIPT_JAVA_AUTOUPDATE_KEY = "de.griefed.serverpackcreator.script.java.autoupdate"
    }

    /**
     * Fallback-value for automatic updates of the SPC_JAVA_SPC script-placeholder.
     */
    val fallbackJavaScriptAutoupdateEnabled = true

    /**
     * Paths to Java installations available to SPC for automatically updating the script variables of a given server pack
     * configuration.
     * * key: Java version
     * * value: Path to the Java .exe or binary
     *
     * If you plan on overwriting this property, make sure to format they key-value-pairs as follows:
     * * key: `de.griefed.serverpackcreator.script.java` followed by the number representing the Java version
     * * value: Valid path to a Java installation corresponding to the number used in the key
     */
    var javaPaths = HashMap<String, String>(256)
        get() {
            val paths = HashMap<String, String>(256)
            var path: String
            var position: String
            for (i in 8..255) {
                position = SCRIPT_JAVA_PATHS_PREFIX + i
                path = store.properties.getProperty(position, "")
                if (checkJavaPath(path)) {
                    paths[i.toString()] = path
                    store.properties.setProperty(position, path)
                }
            }
            field = paths
            return paths
        }
        set(values) {
            var position: Int?
            var newKey: String
            val paths = HashMap<String, String>(256)
            for (i in 8..255) {
                store.properties.remove(SCRIPT_JAVA_PATHS_PREFIX + i)
            }
            for ((key, value) in values) {
                if (!checkJavaPath(value)) {
                    continue
                }
                position = key.replace(SCRIPT_JAVA_PATHS_PREFIX, "").toIntOrNull()
                newKey = SCRIPT_JAVA_PATHS_PREFIX + position
                if (position != null && 8 <= position && position < 256) {
                    store.properties.setProperty(newKey, value)
                    paths[newKey] = value
                }
            }
            field = paths
            log.info("Available Java paths for scripts:")
            for ((key, value) in field) {
                log.info("Java $key path: $value")
            }
        }

    /**
     * Whether to automatically update the `SPC_JAVA_SPC`-placeholder in the script variables
     * table with a Java path matching the required Java version for the Minecraft server.
     */
    var isJavaScriptAutoupdateEnabled = fallbackJavaScriptAutoupdateEnabled
        get() {
            field = store.getBool(SCRIPT_JAVA_AUTOUPDATE_KEY, fallbackJavaScriptAutoupdateEnabled)
            return field
        }
        set(value) {
            store.setBool(SCRIPT_JAVA_AUTOUPDATE_KEY, value)
            field = value
            log.info("Automatically update SPC_JAVA_SPC-placeholder in script variables table set to: $field")
        }

    /**
     * The one global Java path, acquired from the system when unset or invalid. Nothing in ServerPackCreator reads it:
     * generation takes Java per Minecraft version from [javaPaths].
     */
    @Deprecated(
        "Nothing reads the global Java path; " +
            "ServerPackCreator picks Java per Minecraft version with javaPath(javaVersion)."
    )
    var javaPath = "java"
        get() {
            val prop = store.properties.getProperty(JAVA_FOR_SERVER_INSTALL_KEY, null)
            field = if (checkJavaPath(prop)) {
                prop
            } else {
                val acquired = acquireJavaPath()
                store.properties.setProperty(JAVA_FOR_SERVER_INSTALL_KEY, acquired)
                acquired
            }
            return field
        }
        set(value) {
            if (checkJavaPath(value)) {
                store.properties.setProperty(JAVA_FOR_SERVER_INSTALL_KEY, value)
                field = value
                log.info("Java path set to: $field")
            } else {
                log.error("Invalid Java path specified: $value")
            }
        }

    /**
     * Check the given path to a Java installation for validity and return it, if it is valid. If the
     * passed path is a UNIX symlink or Windows lnk, it is resolved, then returned. If the passed path
     * is considered invalid, the system default is acquired and returned.
     *
     * [pathToJava] — The path to check for whether it is a valid Java installation. Returns returns the path to
     * the Java installation. If user input was incorrect, SPC will try to acquire the path automatically.
     *
     * @author Griefed
     */
    fun acquireJavaPath(pathToJava: String? = null): String {
        var checkedJavaPath: String
        try {
            if (!pathToJava.isNullOrBlank()) {
                if (checkJavaPath(pathToJava)) {
                    return pathToJava
                }
                if (checkJavaPath("$pathToJava.exe")) {
                    return "$pathToJava.exe"
                }
                if (checkJavaPath("$pathToJava.lnk")) {
                    return FileUtilities.resolveLink(File("$pathToJava.lnk"))
                }
            }
            checkedJavaPath = SystemUtilities.acquireJavaPathFromSystem()
            log.debug("Acquired path to Java installation: $checkedJavaPath")
        } catch (ex: NullPointerException) {
            log.info("Java setting invalid or otherwise not usable. Using system default.")
            checkedJavaPath = SystemUtilities.acquireJavaPathFromSystem()
            log.debug("Automatically acquired path to Java installation: $checkedJavaPath", ex)
        } catch (ex: InvalidFileTypeException) {
            log.info("Java setting invalid or otherwise not usable. Using system default.")
            checkedJavaPath = SystemUtilities.acquireJavaPathFromSystem()
            log.debug("Automatically acquired path to Java installation: $checkedJavaPath", ex)
        } catch (ex: IOException) {
            log.info("Java setting invalid or otherwise not usable. Using system default.")
            checkedJavaPath = SystemUtilities.acquireJavaPathFromSystem()
            log.debug("Automatically acquired path to Java installation: $checkedJavaPath", ex)
        }
        return checkedJavaPath
    }

    /**
     * Check whether the given path is a valid Java specification.
     *
     * [pathToJava] — Path to the Java executable.
     *
     * @author Griefed
     */
    private fun checkJavaPath(pathToJava: String?): Boolean {
        if (pathToJava.isNullOrBlank()) {
            return false
        }
        if (checkedJavas.containsKey(pathToJava)) {
            return checkedJavas[pathToJava]!!
        }
        val result: Boolean
        when (FileUtilities.checkFileType(pathToJava)) {
            FileType.FILE -> {
                result = testJava(pathToJava)
            }

            FileType.LINK, FileType.SYMLINK -> {
                result = try {
                    testJava(FileUtilities.resolveLink(File(pathToJava)))
                } catch (ex: InvalidFileTypeException) {
                    log.error("Could not read Java link/symlink.", ex)
                    false
                } catch (ex: IOException) {
                    log.error("Could not read Java link/symlink.", ex)
                    false
                }
            }

            FileType.DIRECTORY -> {
                log.error("Directory specified. Path to Java must lead to a lnk, symlink or file.")
                result = false
            }

            FileType.INVALID -> result = false
        }
        checkedJavas[pathToJava] = result
        return result
    }

    /**
     * Test for a valid Java specification by running `<pathToJava> -version`: a path that starts and exits
     * successfully (code 0) within [probeTimeoutMillis] is considered a correct specification. An executable that
     * merely starts and stops has said nothing about being a Java, so a non-zero exit is rejected.
     *
     * The output is discarded rather than piped, so the probe can never block on a full pipe and no stream is
     * left to close. A probe still running at the bound is killed and rejected, and so is one that cannot be
     * started.
     *
     * [pathToJava] — Path to the java executable/binary. Returns `true` if the specified file is a valid Java
     * executable/binary.
     *
     * @author Griefed
     */
    private fun testJava(pathToJava: String): Boolean {
        val process = try {
            ProcessBuilder(listOf(pathToJava, "-version"))
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .start()
        } catch (e: IOException) {
            log.error("Invalid Java specified.", e)
            return false
        }
        return try {
            val exited = process.waitFor(probeTimeoutMillis, TimeUnit.MILLISECONDS)
            when {
                !exited -> {
                    log.error("$pathToJava -version did not finish within $probeTimeoutMillis ms. Invalid Java specified.")
                    false
                }

                process.exitValue() != 0 -> {
                    log.error("$pathToJava -version exited with code ${process.exitValue()}. Invalid Java specified.")
                    false
                }

                else -> true
            }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        } finally {
            // A Java path is often a wrapper (a shim, a version manager); its children are collected before
            // the wrapper dies, because once it is gone they are re-parented and no longer its descendants.
            val started = process.toHandle().descendants().toList()
            process.destroyForcibly()
            started.forEach { it.destroyForcibly() }
        }
    }

    /** Whether the deprecated global [javaPath] names a working Java. */
    @Deprecated(
        "Checks the global Java path, which nothing reads; " +
            "ServerPackCreator picks Java per Minecraft version with javaPath(javaVersion)."
    )
    @Suppress("DEPRECATION")
    fun javaAvailable() = checkJavaPath(javaPath)

    /**
     * Get the path to the specified Java executable/binary, wrapped in an [Optional] for your
     * convenience.
     *
     * [javaVersion] — The Java version to acquire the path for.
     *
     * @author Griefed
     */
    fun javaPath(javaVersion: Int) =
        if (javaPaths.containsKey(javaVersion.toString())
            && javaPaths[javaVersion.toString()]?.let { File(it).isFile } == true
        ) {
            Optional.ofNullable(javaPaths[javaVersion.toString()])
        } else {
            Optional.empty()
        }

    /**
     * Get the path to the specified Java executable/binary, wrapped in an [Optional] for your
     * convenience.
     *
     * [javaVersion] — The Java version to acquire the path for.
     *
     * @author Griefed
     */
    fun javaPath(javaVersion: String) = javaPath(javaVersion.toInt())
}
