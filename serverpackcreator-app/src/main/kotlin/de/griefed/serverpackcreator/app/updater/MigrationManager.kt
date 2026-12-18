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
package de.griefed.serverpackcreator.app.updater

import Translations
import com.electronwill.nightconfig.toml.TomlParser
import de.comahe.i18n4k.Locale
import de.griefed.serverpackcreator.api.ApiProperties
import de.griefed.serverpackcreator.api.settings.ScriptTemplatesConfig
import de.griefed.serverpackcreator.api.settings.WebserviceConfig
import de.griefed.serverpackcreator.api.utilities.common.filteredWalk
import de.griefed.serverpackcreator.api.utilities.common.readText
import net.lingala.zip4j.ZipFile
import org.apache.logging.log4j.kotlin.cachedLoggerOf
import java.io.File
import java.io.IOException
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.util.*

/**
 * The migration manager of ServerPackCreator is responsible for determining update-steps between a
 * given old version and a given new version. The determined steps between updates are then executed
 * in order to ensure a users environment is up-to-date, even when skipping multiple versions when
 * updating.
 *
 * This does not guarantee a safe update when updating between major versions, as major versions
 * tend to contain breaking changes, and depending on those changes there will still be a need for
 * the user to ensure they can safely update. One example would be major version 3 to major version
 * 4, where the Java version required by ServerPackCreator will rise from Java 8 to Java 17 or
 * later.<br></br> Aas this is not something ServerPackCreator can take care of, it is a good example for
 * a migration which this manager can not take care of.
 *
 * Other migrations, such as updating the `log4j2.xml` and the logs-directory inside said file
 * can and will be taken care of.
 *
 * Some migrations will require the user to restart ServerPackCreator for the executed migrations to
 * take full effect. A given migration method which executes such migrations should register a
 * migration message informing the user about the need to restart SPC.
 *
 * Migration messages are displayed in a dialog when using the GUI as well as printed to the
 * serverpackcreator.log.
 *
 * @author Griefed
 */
@Suppress("unused")
class MigrationManager internal constructor(
    private val apiProperties: ApiProperties,
    private val tomlParser: TomlParser,
    /** 10.0.0's rolling step; a parameter only so a test can make it fail. */
    private val logRolling: (String) -> LogRollingMigration.Outcome = LogRollingMigration::migrate
) {
    private val log by lazy { cachedLoggerOf(this.javaClass) }
    private val migrationMethods = MigrationMethods()
    private val previous: String = apiProperties.oldVersion()
    private val current: String = apiProperties.apiVersion
    private val alphaBetaDev = ".*(alpha|beta|dev).*".toRegex()
    private val release = "[0-9]+.[0-9]+.[0-9]+".toRegex()
    /** What the migrations reported, in the order they ran. Read by the GUI after startup to show the user what changed. */
    val migrationMessages: MutableList<MigrationMessage> = ArrayList(10)

    /**
     * Perform necessary migrations from the old version to the current version being used.
     *
     * @author Griefed
     */
    fun migrate() {
        if (previous.isEmpty()) {
            log.info("No old version received. Assuming first time run.")
            apiProperties.setOldVersion(current)
            return
        }
        if (current.matches(alphaBetaDev)) {
            log.info("No migrations to execute. Running alpha, beta or dev version.")
            return
        }
        if (previous.matches(alphaBetaDev)) {
            log.info("No migrations to execute. Upgrading from alpha, beta or dev version.")
            return
        }
        if (!current.matches(release)) {
            log.info("No migrations to execute. Running development branch.")
            return
        }
        if (isOlder(previous, current)) {
            log.info("No migrations to execute. User went back a version. From $previous to $current.")
            return
        }
        if (previous == current) {
            log.info("No migrations to execute. User has not updated.")
        }
        val migrationMethods = getMigrationMethods(previous, current)
        if (migrationMethods.isNotEmpty()) {
            for (method in migrationMethods) {
                log.info("Resolving migrations for: ${toSemantic(method.name)}")
                try {
                    method.isAccessible = true
                    method.invoke(this.migrationMethods)
                } catch (ex: IllegalAccessException) {
                    log.error(
                        "Could not access migration-method: ${method.name}. Please report this on GitHub and include the logs!",
                        ex
                    )
                } catch (ex: InvocationTargetException) {
                    log.error(
                        "Could not invoke migration-method: ${method.name}. Please report this on GitHub and include the logs!",
                        ex
                    )
                }
            }
        } else {
            log.info("No migrations to execute.")
        }
        apiProperties.setOldVersion(current)
    }

    /**
     * Whether [old] is an older version than [checkAgainst], the version currently in use.
     *
     * @author Griefed
     */
    private fun isOlder(old: String, checkAgainst: String): Boolean {
        return older(
            semantics(old), semantics(checkAgainst)
        )
    }

    /** Orders versions by major, then minor, then patch. As text, 10.0.0 would sort before 9.0.0. */
    private val versionOrder: Comparator<String> =
        compareBy({ semantics(it)[0] }, { semantics(it)[1] }, { semantics(it)[2] })

    /**
     * The migration-methods to execute for a move from [oldVersion] to [currentVersion], in version order: every
     * method whose version is newer than [oldVersion] and not newer than [currentVersion]. A synthetic method, which
     * the compiler adds for a lambda and names after the method holding it, is no migration.
     *
     * @author Griefed
     */
    private fun getMigrationMethods(oldVersion: String, currentVersion: String): List<Method> =
        migrationMethods.javaClass.declaredMethods
            .filterNot { it.isSynthetic }
            .map { method -> toSemantic(method.name.replace(LAMBDA_SUFFIX, "")) to method }
            .filter { (version, _) -> isNewer(oldVersion, version) && versionOrder.compare(version, currentVersion) <= 0 }
            .sortedWith(compareBy(versionOrder) { it.first })
            .map { (_, method) -> method }

    /**
     * [textVersion] converted to a semantic representation, usable in version comparisons.
     *
     * @author Griefed
     */
    private fun toSemantic(textVersion: String): String {
        return textVersion.replace(
            "Zero", "0"
        ).replace(
            "One", "1"
        ).replace(
            "Two", "2"
        ).replace(
            "Three", "3"
        ).replace(
            "Four", "4"
        ).replace(
            "Five", "5"
        ).replace(
            "Six", "6"
        ).replace(
            "Seven", "7"
        ).replace(
            "Eight", "8"
        ).replace(
            "Nine", "9"
        ).replace(
            "Point", "."
        )
    }

    /**
     * Whether the semantic version numbers [checkAgainst] represent an older version than [old].
     *
     * @author Griefed
     */
    private fun older(old: IntArray, checkAgainst: IntArray): Boolean {
        // Current MAJOR version smaller?
        if (checkAgainst[0] < old[0]) {
            return true
        }

        return (
                // Current MAJOR version equal and current MINOR version smaller?
                checkAgainst[0] == old[0] && checkAgainst[1] < old[1])
                // Current MAJOR version equal, current MINOR equal, current PATCH version smaller?
                || (checkAgainst[0] == old[0] && checkAgainst[1] == old[1] && checkAgainst[2] < old[2])
    }

    /**
     * The major, minor and patch numbers of [version].
     *
     * @author Griefed
     */
    private fun semantics(version: String): IntArray {
        return version.replace(LAMBDA_SUFFIX, "").split(Regex("\\.")).map { it.toInt() }.toIntArray()
    }

    /**
     * Whether [checkAgainst], the version a migration-method represents, is newer than [old], the
     * version currently in use.
     *
     * @author Griefed
     */
    private fun isNewer(old: String, checkAgainst: String): Boolean {
        return newer(
            semantics(old), semantics(checkAgainst)
        )
    }

    /**
     * Whether the semantic version numbers [checkAgainst] represent a newer version than [old].
     *
     * @author Griefed
     */
    private fun newer(old: IntArray, checkAgainst: IntArray): Boolean {
        // Method MAJOR bigger?
        if (checkAgainst[0] > old[0]) {
            return true
        }

        return (
                // Method MAJOR version equal and method MINOR bigger?
                checkAgainst[0] == old[0] && checkAgainst[1] > old[1])
                // Method MAJOR equal, method MINOR equal, method PATCH bigger?
                || (checkAgainst[0] == old[0] && checkAgainst[1] == old[1] && checkAgainst[2] > old[2])
    }

    /**
     * A migration message include any and all information for a particular migration which has taken
     * place during the startup of ServerPackCreator. It contains the
     *
     * @author Griefed
     */
    class MigrationMessage(
        private val fromVersion: String, private val toVersion: String, private val changes: MutableList<String> = ArrayList(20)
    ) {

        /** The version migrated from. */
        fun fromVersion(): String {
            return fromVersion
        }

        /** The version migrated to. */
        fun toVersion(): String {
            return toVersion
        }

        /** What the migration changed, one message per change. */
        fun changes(): List<String> {
            return changes
        }

        /** How many changes there were — what a caller checks before deciding to show anything at all. */
        fun count(): Int {
            return changes.size
        }

        /** The formatted report, identical to [toString]. Kept because the GUI dialogs call it by that name. */
        fun get(): String {
            return toString()
        }

        /** The report as shown to the user: a header naming both versions, then the changes numbered. */
        override fun toString(): String {
            val header = "From $fromVersion to $toVersion the following changes were made:\n"
            val content = StringBuilder()
            content.append(header).append("\n")
            for (i in changes.indices) {
                content.append("  (").append(i + 1).append("): ").append(changes[i]).append("\n")
            }
            return content.toString()
        }
    }

    /**
     * Inner class which holds all methods responsible for performing migration-steps.
     * **ONLY** methods which perform migration steps are allowed here!
     *
     * @author Griefed
     */
    @Suppress("FunctionName")
    private inner class MigrationMethods {
        /**
         * Migrate the log4j2.xml to the new settings due to home-directory preparations.
         *
         * @author Griefed
         */
        private fun ThreePointOneFivePointZero() {
            try {
                val changes: MutableList<String> = ArrayList(10)
                val log4J2Xml = File(
                    apiProperties.homeDirectory, "log4j2.xml"
                )
                val oldLogs = "<Property name=\"log-path\">logs</Property>"
                val newLogs = ("<Property name=\"log-path\">${apiProperties.logsDirectory}</Property>")
                var log4j: String = log4J2Xml.readText(Charsets.UTF_8)
                var changed = false
                if (log4j.contains(oldLogs)) {
                    changed = true
                    log4j = log4j.replace(
                        oldLogs, newLogs
                    )
                    val message: String =
                        Translations.migrationmanager_migration_threepointonefilepointzero_directory(apiProperties.logsDirectory)
                    changes.add(message)
                }
                if (log4j.contains("<Configuration status=\"WARN\">")) {
                    changed = true
                    log4j = log4j.replace(
                        "<Configuration status=\"WARN\">", "<Configuration monitorInterval=\"30\">"
                    )
                    changes.add(
                        Translations.migrationmanager_migration_threepointonefilepointzero_interval.toString()
                    )
                }
                if (changed) {
                    log4J2Xml.writeText(log4j)
                    changes.add(
                        Translations.migrationmanager_migration_threepointonefilepointzero_restart.toString()
                    )
                }
                if (changes.isNotEmpty()) {
                    migrationMessages.add(
                        MigrationMessage(
                            previous, current, changes
                        )
                    )
                }
            } catch (ex: IOException) {
                log.error(
                    "Error reading/writing log4j2.xml.", ex
                )
            }
        }

        /**
         * Reports the database-URI property rename that Spring Boot 4 forced, and normalises the stored
         * value onto the live key.
         *
         * Spring Boot 4.0.0 retired `spring.data.mongodb.uri` in favour of `spring.mongodb.uri`. Reading
         * [WebserviceConfig.databaseUri] performs the carry-over by itself, on every build type — this
         * method exists for the part that read cannot do, which is telling the operator. Anything *they*
         * own that still writes the old key — their own `overrides.properties`, a container environment, a
         * deployment script — is silently ignored by Spring, and only a message can point them at it.
         */
        private fun NinePointZeroPointZero() {
            val changes: MutableList<String> = ArrayList(1)
            if (apiProperties.webserviceConfig.hasLegacyDatabaseUri) {
                // Reading is what carries the value over to the live key; the value itself is not logged,
                // because it routinely contains a password.
                apiProperties.webserviceConfig.databaseUri
                changes.add(
                    Translations.migrationmanager_migration_ninepointzeropointzero_databaseuri(
                        WebserviceConfig.LEGACY_DATABASE_URI_KEY, WebserviceConfig.DATABASE_URI_KEY
                    ).toString()
                )
            }

            if (changes.isNotEmpty()) {
                migrationMessages.add(
                    MigrationMessage(
                        previous, current, changes
                    )
                )
            }
        }

        private fun FourPointZeroPointZero() {
            val changes: MutableList<String> = ArrayList(10)
            if (File(apiProperties.homeDirectory, "plugins").isDirectory && File(
                    apiProperties.homeDirectory, "addons"
                ).renameTo(apiProperties.pluginsDirectory)
            ) {
                changes.add(Translations.migrationmanager_migration_fourpointzeropointzero_addons.toString())
                val disabled = File(apiProperties.pluginsDirectory, "disabled.txt")
                val contents = disabled.readText()
                for (file in apiProperties.pluginsDirectory.filteredWalk(listOf(".jar"))) {
                    val id = ZipFile(file).use {
                        tomlParser.parse(
                            it.getInputStream(it.getFileHeader("addon.toml")).readText()
                        ).get<String>("id")
                    }
                    if (!contents.contains(id)) {
                        disabled.appendText(id)
                        changes.add(Translations.migrationmanager_migration_fourpointzeropointzero_addons_disabled(id))
                    }
                }
            }

            if (apiProperties.language.language.lowercase() == "en_us") {
                val old = apiProperties.language.language.split("_")
                apiProperties.changeLocale(Locale.of("en_GB"))
                changes.add(Translations.migrationmanager_migration_fourpointzeropointzero_locale(old))
            }

            if (changes.isNotEmpty()) {
                migrationMessages.add(
                    MigrationMessage(
                        previous, current, changes
                    )
                )
            }
        }

        /**
         * Carries the start-script templates a pre-6.0.0 installation listed under
         * [ScriptTemplatesConfig.LEGACY_SCRIPT_TEMPLATES_KEY] into the per-type templates, keeping the default for
         * every type the list does not name. The list is read from the properties file, the only place that still
         * holds it, and nothing is carried once a per-type template is configured, because that is the newer choice.
         */
        private fun SixPointZeroPointZero() {
            val stored = storedProperties()
            val listed = stored.getProperty(ScriptTemplatesConfig.LEGACY_SCRIPT_TEMPLATES_KEY) ?: return
            val prefix = ScriptTemplatesConfig.START_SCRIPT_TEMPLATES_PREFIX
            if (stored.stringPropertyNames().any { it.startsWith(prefix) }) {
                return
            }
            val templates = apiProperties.defaultStartScriptTemplates()
            val carried = listed.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                .map { entry ->
                    val named = File(entry)
                    if (named.isAbsolute) named else File(apiProperties.serverFilesDirectory, entry)
                }
                .filter { template -> isCarriedTemplate(template, templates.keys) }
                .associateBy({ it.extension.lowercase() }, { it.absolutePath })
            if (carried.isEmpty()) {
                return
            }
            templates.putAll(carried)
            apiProperties.startScriptTemplates = templates
            apiProperties.saveProperties(apiProperties.serverPackCreatorPropertiesFile)
            val changes = carried.map { (type, path) ->
                Translations.migrationmanager_migration_sixpointzeropointzero_scripts_template("$type = $path")
            }
            migrationMessages.add(MigrationMessage(previous, current, changes.toMutableList()))
        }

        /**
         * Brings a home `log4j2.xml` up to 10.0.0's, which a home never gets otherwise, since it keeps the file it was
         * first given. It gains an entry for `PluginsLogger` where it has none, writing where its `AddonsLogger` writes,
         * and ServerPackCreator's appenders move to rolling by size and age where their rolling is one a release shipped
         * ([LogRollingMigration]). The file is written once, and every change and every appender left alone is reported.
         */
        private fun OneZeroPointZeroPointZero() {
            val log4j2Xml = File(apiProperties.homeDirectory, "log4j2.xml")
            try {
                if (!log4j2Xml.isFile) {
                    return
                }
                val original = log4j2Xml.readText(Charsets.UTF_8)
                val changes = mutableListOf<String>()
                var migrated = original
                withPluginsLogger(migrated)?.let { withLogger ->
                    migrated = withLogger
                    changes.add(
                        Translations.migrationmanager_migration_tenpointzeropointzero_pluginslogger(log4j2Xml.absolutePath)
                    )
                }
                val rolling = rollingOrNull(log4j2Xml, migrated)
                if (rolling == null) {
                    changes.add(Translations.migrationmanager_migration_tenpointzeropointzero_logrolling_failed(log4j2Xml.absolutePath))
                } else {
                    rolling.migrated?.let { withRolling -> migrated = withRolling }
                    changes.addAll(rollingChanges(log4j2Xml, rolling))
                }
                if (migrated != original) {
                    log4j2Xml.writeText(migrated, Charsets.UTF_8)
                }
                if (changes.isNotEmpty()) {
                    migrationMessages.add(MigrationMessage(previous, current, changes))
                }
            } catch (ex: IOException) {
                log.error("Could not read or write $log4j2Xml.", ex)
            }
        }
    }

    /**
     * [log4j2Xml]'s rolling moved by [logRolling], or `null` when that failed. A failure is logged and leaves the file's
     * other 10.0.0 change standing; a stack overflow counts, since the step reads the file with regular expressions.
     */
    private fun rollingOrNull(file: File, log4j2Xml: String): LogRollingMigration.Outcome? = try {
        logRolling(log4j2Xml)
    } catch (ex: RuntimeException) {
        log.error("Could not move the log rolling of $file. It was left as it is.", ex)
        null
    } catch (ex: StackOverflowError) {
        log.error("Could not move the log rolling of $file. It was left as it is.", ex)
        null
    }

    /** What moving [file]'s log rolling did, as reported to the user, and logged for a run without a window. */
    private fun rollingChanges(file: File, outcome: LogRollingMigration.Outcome): List<String> {
        val changes = mutableListOf<String>()
        if (!outcome.readable) {
            log.warn("$file is no well-formed XML, so its log rolling was left as it is.")
            changes.add(Translations.migrationmanager_migration_tenpointzeropointzero_logrolling_unreadable(file.absolutePath))
        }
        if (outcome.moved.isNotEmpty()) {
            log.info("$file: ${outcome.moved} now roll over at 50 MB as well, and delete their archives older than 30 days.")
            changes.add(
                Translations.migrationmanager_migration_tenpointzeropointzero_logrolling_moved(
                    file.absolutePath, outcome.moved.joinToString(", ")
                )
            )
        }
        if (outcome.customised.isNotEmpty()) {
            log.warn("$file: the log rolling of ${outcome.customised} matches no shipped configuration and was left as it is.")
            changes.add(
                Translations.migrationmanager_migration_tenpointzeropointzero_logrolling_customised(
                    file.absolutePath, outcome.customised.joinToString(", ")
                )
            )
        }
        return changes
    }

    /** The properties file as it is stored on disk, empty when there is none or it cannot be read. */
    private fun storedProperties(): Properties {
        val stored = Properties()
        val file = apiProperties.serverPackCreatorPropertiesFile
        if (file.isFile) {
            try {
                file.inputStream().use { stored.load(it) }
            } catch (ex: IOException) {
                log.error("Could not read $file, so no migration reads what it stores.", ex)
            }
        }
        return stored
    }

    /**
     * Whether a template a pre-6.0.0 list names becomes a per-type template: not a default, which the per-type
     * templates already hold, and only an existing file of a script type ServerPackCreator generates.
     */
    private fun isCarriedTemplate(template: File, scriptTypes: Set<String>): Boolean = when {
        template.name.startsWith("default_template") -> false
        template.extension.lowercase() !in scriptTypes -> {
            log.warn("Not carrying the start-script template $template over: ${template.extension} is no script type.")
            false
        }
        !template.isFile -> {
            log.warn("Not carrying the start-script template $template over: it does not exist. The default stays.")
            false
        }
        else -> true
    }

    /**
     * [log4j2Xml] with a copy of its `AddonsLogger` entry, renamed `PluginsLogger`, added as its last logger; `null`
     * when it already declares `PluginsLogger` or has no `AddonsLogger` entry to copy. An entry inside a comment counts
     * as absent, a self-closing entry is copied as one, and the copy of a full entry never reaches past the next
     * `<Logger`. The added lines end the way the file's lines end.
     */
    private fun withPluginsLogger(log4j2Xml: String): String? {
        val comments = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL).findAll(log4j2Xml).map { it.range }.toList()
        val uncommented = { match: MatchResult -> comments.none { comment -> match.range.first in comment } }
        if (Regex("""<Logger\s+name="PluginsLogger"""").findAll(log4j2Xml).any(uncommented)) {
            return null
        }
        val addonsLoggerEntry = Regex(
            """<Logger\s+name="AddonsLogger"(?:[^>]*?/>|(?:(?!<Logger).)*?</Logger>)""",
            RegexOption.DOT_MATCHES_ALL
        )
        val addonsLogger = addonsLoggerEntry.findAll(log4j2Xml).firstOrNull(uncommented) ?: return null
        val loggersEnd = Regex("</Loggers>").findAll(log4j2Xml).lastOrNull(uncommented)?.range?.first ?: return null
        val lineEnd = if (log4j2Xml.contains("\r\n")) "\r\n" else "\n"
        val entry = addonsLogger.value.replaceFirst("name=\"AddonsLogger\"", "name=\"PluginsLogger\"")
        val entryLineStart = log4j2Xml.lastIndexOf('\n', addonsLogger.range.first) + 1
        val entryIndent = log4j2Xml.substring(entryLineStart, addonsLogger.range.first).takeIf { it.isBlank() } ?: ""
        val closingLineStart = log4j2Xml.lastIndexOf('\n', loggersEnd) + 1
        return if (log4j2Xml.substring(closingLineStart, loggersEnd).isBlank()) {
            val before = log4j2Xml.substring(0, closingLineStart)
            before + lineEnd + entryIndent + entry + lineEnd + log4j2Xml.substring(closingLineStart)
        } else {
            log4j2Xml.substring(0, loggersEnd) + entry + log4j2Xml.substring(loggersEnd)
        }
    }

    internal companion object {
        /**
         * Strips the synthetic suffix the Kotlin compiler appends to the name of a method that carries
         * a lambda — `$0lambda$1`, or a bare `$lambda$` — so a migration method's declared name still
         * reads as the version it migrates to.
         *
         * A single source of truth on purpose: method discovery and version parsing both need it, and two
         * escaping-heavy copies would drift apart silently, leaving a migration undiscovered rather than
         * failing.
         */
        internal val LAMBDA_SUFFIX = $$"\\$[0-9]*lambda\\$[0-9]*".toRegex()
    }
}