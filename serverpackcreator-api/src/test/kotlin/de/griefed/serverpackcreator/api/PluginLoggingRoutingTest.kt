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

import com.electronwill.nightconfig.core.CommentedConfig
import de.griefed.serverpackcreator.api.plugins.swinggui.ExtensionConfigPanel
import de.griefed.serverpackcreator.api.plugins.swinggui.ExtensionTab
import io.mockk.mockk
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.core.Logger
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import java.io.File
import java.util.Optional

/**
 * Pins that plugin output reaches `plugins.log`: the API hands plugins `PluginsLogger`, and `AddonsLogger`, the name
 * older plugins ask log4j for themselves, is routed to the same appender.
 *
 * A logger name with no configuration behind it still works: it inherits Root and writes `serverpackcreator.log`,
 * the one file a user is told *not* to read when a plugin misbehaves. So the extension points are asserted to hand
 * out the name, and the log4j configurations to route it.
 *
 * The runtime check alone would pin the *test* configuration: `src/test/resources/log4j2.xml` shadows the shipped
 * file on the test classpath, so a green runtime assertion says nothing about what users get. The shipped resource
 * is therefore read from disk as well, and both copies are asserted so they cannot drift apart.
 */
internal class PluginLoggingRoutingTest {

    /** Repository root, found by walking up from this module rather than assuming a working directory. */
    private val repositoryRoot: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .firstOrNull { File(it, ".gitignore").isFile && File(it, ".git").exists() }
        ?: File("..").absoluteFile

    /** The shipped log4j configuration and the one this JVM reads. */
    private val configurations = listOf(
        "serverpackcreator-api/src/main/resources/log4j2.xml",
        "serverpackcreator-api/src/test/resources/log4j2.xml"
    )

    /** The logger name every plugin logs through. Changing it is a published-API behaviour change. */
    private val pluginLoggerName = "PluginsLogger"

    /** The name plugins written before [pluginLoggerName] existed ask log4j for themselves. */
    private val legacyPluginLoggerName = "AddonsLogger"

    /** The appender that writes `plugins.log`, and the only appender a plugin's output belongs in. */
    private val pluginsAppenderName = "PluginsLogger"

    /**
     * The name plugins log through resolves to a logger that writes the plugins appender — not to Root.
     *
     * Asserts on the appenders log4j actually resolved, rather than on the logger's name, because a name with no
     * configuration behind it still produces a perfectly functional logger inheriting Root's appenders.
     */
    @Test
    fun pluginLoggerNameWritesThePluginsAppender() {
        val logger = LogManager.getLogger(pluginLoggerName) as Logger
        val appenders = logger.appenders.keys
        Assertions.assertTrue(
            appenders.contains(pluginsAppenderName),
            "Logger '$pluginLoggerName' must write '$pluginsAppenderName', but resolved to $appenders. " +
                    "A plugin logging through it lands in serverpackcreator.log instead of plugins.log."
        )
    }

    /**
     * Both the shipped and the test log4j configuration declare the logger, routed to the plugins appender.
     *
     * The shipped file is the one users get and the test file is the only one this JVM reads, so a fix applied
     * to one and not the other is green here and broken in the artifact — or the reverse.
     */
    @Test
    fun bothLog4jConfigurationsDeclareThePluginLogger() {
        for (relativePath in configurations) {
            val configuration = File(repositoryRoot, relativePath)
            Assertions.assertTrue(configuration.isFile, "$relativePath must exist.")
            val declaration = Regex(
                """<Logger\s+name="$pluginLoggerName".*?</Logger>""",
                setOf(RegexOption.DOT_MATCHES_ALL)
            ).find(configuration.readText())
            Assertions.assertNotNull(
                declaration,
                "$relativePath must declare a <Logger name=\"$pluginLoggerName\">; without it plugin output " +
                        "falls through to Root and lands in serverpackcreator.log."
            )
            Assertions.assertTrue(
                declaration?.value.orEmpty().contains("""ref="$pluginsAppenderName""""),
                "$relativePath declares '$pluginLoggerName' but does not route it to '$pluginsAppenderName'."
            )
        }
    }

    /** Both Swing extension points hand a plugin the logger every other part of a plugin logs through. */
    @Test
    fun theSwingExtensionPointsHandAPluginThePluginLogger() {
        val tab = object : ExtensionTab(mockk(), mockk(), mockk(), Optional.empty(), Optional.empty()) {
            val handedOut: String get() = log.name
        }
        val panel = object : ExtensionConfigPanel(
            mockk(), mockk(), mockk(), mockk(), Optional.empty(), "Logging test", "logging-test"
        ) {
            val handedOut: String get() = pluginsLog.name
            override fun serverPackExtensionConfig() = ArrayList<CommentedConfig>()
            override fun setServerPackExtensionConfig(serverPackExtensionConfig: ArrayList<CommentedConfig>) {}
            override fun clear() {}
        }

        Assertions.assertEquals(pluginLoggerName, tab.handedOut, "ExtensionTab.log")
        Assertions.assertEquals(pluginLoggerName, panel.handedOut, "ExtensionConfigPanel.pluginsLog")
    }

    /**
     * A plugin that asks log4j for [legacyPluginLoggerName] itself, as plugins written before [pluginLoggerName]
     * existed do, still writes the plugins appender, at runtime and in both configurations.
     */
    @Test
    fun theLegacyPluginLoggerNameWritesThePluginsAppender() {
        val appenders = (LogManager.getLogger(legacyPluginLoggerName) as Logger).appenders.keys
        Assertions.assertTrue(
            appenders.contains(pluginsAppenderName),
            "Logger '$legacyPluginLoggerName' must write '$pluginsAppenderName', but resolved to $appenders."
        )
        for (relativePath in configurations) {
            val declaration = Regex(
                """<Logger\s+name="$legacyPluginLoggerName".*?</Logger>""",
                setOf(RegexOption.DOT_MATCHES_ALL)
            ).find(File(repositoryRoot, relativePath).readText())
            Assertions.assertTrue(
                declaration?.value.orEmpty().contains("""ref="$pluginsAppenderName""""),
                "$relativePath must route '$legacyPluginLoggerName' to '$pluginsAppenderName', or a plugin " +
                        "asking for it by name lands in serverpackcreator.log."
            )
        }
    }
}
