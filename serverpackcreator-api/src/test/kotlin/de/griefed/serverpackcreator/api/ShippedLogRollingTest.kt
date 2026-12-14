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

import org.apache.logging.log4j.Level
import org.apache.logging.log4j.core.LoggerContext
import org.apache.logging.log4j.core.config.ConfigurationSource
import org.apache.logging.log4j.core.config.xml.XmlConfiguration
import org.apache.logging.log4j.status.StatusData
import org.apache.logging.log4j.status.StatusListener
import org.apache.logging.log4j.status.StatusLogger
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import java.time.Duration
import java.time.Instant
import java.util.Collections

/**
 * The shipped logging configuration, which the GUI, the CLI and the webservice all run on: a log rolls over at its size
 * as well as at a start, into an archive named with an index, and that rollover deletes the archives older than 30 days
 * among its own and nothing else. Read from disk and started in a context of its own with only the log directory moved,
 * since `src/test/resources/log4j2.xml` shadows the shipped file on the test classpath.
 */
internal class ShippedLogRollingTest {

    @TempDir
    lateinit var scratch: File

    private val repositoryRoot: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .firstOrNull { File(it, ".gitignore").isFile && File(it, ".git").exists() }
        ?: File("..").absoluteFile

    private val shipped = File(repositoryRoot, "serverpackcreator-api/src/main/resources/log4j2.xml")

    private val logs by lazy { File(scratch, "logs").apply { mkdirs() } }
    private val archive by lazy { File(logs, "archive").apply { mkdirs() } }

    /** Runs [block] against the shipped configuration writing below [logs], rolling at [rollAt] where it declares 50 MB. */
    private fun withShippedLogging(rollAt: String = "50 MB", block: (LoggerContext) -> Unit): List<String> {
        val adapted = shipped.readText()
            .replace("<Property name=\"log-path\">logs</Property>", "<Property name=\"log-path\">${logs.absolutePath}</Property>")
            .replace("size=\"50 MB\"", "size=\"$rollAt\"")
        val configuration = File(scratch, "log4j2.xml").apply { writeText(adapted) }
        val errors = Collections.synchronizedList(mutableListOf<String>())
        val listener = object : StatusListener {
            override fun log(data: StatusData) {
                if (data.level.isMoreSpecificThan(Level.ERROR)) {
                    errors += data.formattedStatus
                }
            }

            override fun getStatusLevel(): Level = Level.ERROR

            override fun close() {}
        }
        StatusLogger.getLogger().registerListener(listener)
        val context = LoggerContext("shipped-log-rolling-${System.nanoTime()}")
        try {
            context.start(XmlConfiguration(context, ConfigurationSource(configuration.inputStream(), configuration)))
            block(context)
        } finally {
            context.stop()
            StatusLogger.getLogger().removeListener(listener)
        }
        return errors.toList()
    }

    private fun logPast(context: LoggerContext, name: String, bytes: Int) {
        val line = "x".repeat(200)
        repeat(bytes / line.length + 1) { index -> context.getLogger(name).info("$index $line") }
    }

    private fun aged(name: String, age: Duration): File = File(archive, name).apply {
        writeText("an archive")
        Files.setLastModifiedTime(toPath(), FileTime.from(Instant.now().minus(age)))
    }

    private fun eventually(what: String, condition: () -> Boolean) {
        val until = System.nanoTime() + Duration.ofSeconds(10).toNanos()
        while (!condition()) {
            Assertions.assertTrue(System.nanoTime() < until, what)
            Thread.sleep(50)
        }
    }

    /** The values HELP.md and the behaviour record name: a rollover at 50 MB, and archives kept for 30 days. */
    @Test
    fun theShippedConfigurationRollsAt50MbAndKeepsArchivesFor30Days() {
        val text = shipped.readText()
        Assertions.assertEquals(2, Regex("""<SizeBasedTriggeringPolicy size="50 MB"\s*/>""").findAll(text).count(), "the size trigger of both logs")
        Assertions.assertEquals(2, Regex("""<IfLastModified age="30d"\s*/>""").findAll(text).count(), "the archive age of both logs")
        Assertions.assertEquals(2, Regex("""filePattern="[^"]*%i\.log"""").findAll(text).count(), "both archive names carry an index")
    }

    @Test
    fun aLogPastItsSizeRollsOverIntoAnIndexedArchive() {
        val errors = withShippedLogging(rollAt = "16 KB") { context ->
            logPast(context, "de.griefed.serverpackcreator.app.web.SomeController", 64 * 1024)
        }

        Assertions.assertEquals(emptyList<String>(), errors, "log4j reported configuration errors")
        val archived = archive.listFiles().orEmpty().map { it.name }
        Assertions.assertTrue(
            archived.any { Regex("""serverpackcreator\.\d{2}-\d{2}-\d{4}-\d{2}-\d{2}-\d+\.log""").matches(it) },
            "no indexed archive after 64 KB through a 16 KB trigger: $archived"
        )
        Assertions.assertTrue(File(logs, "serverpackcreator.log").length() < 64 * 1024, "the live log was not rolled")
    }

    /**
     * A rollover deletes its own archives older than 30 days. A younger archive, the other log's archives, an archive in
     * an older naming and any other file stay.
     */
    @Test
    fun aRolloverDeletesOnlyItsOwnArchivesOlderThan30Days() {
        val oldApplication = aged("serverpackcreator.01-01-2026-00-00-1.log", Duration.ofDays(40))
        val oldDateOnly = aged("serverpackcreator.01-02-2026-00-00.log", Duration.ofDays(40))
        val youngApplication = aged("serverpackcreator.12-01-2026-00-00-1.log", Duration.ofDays(1))
        val oldPlugins = aged("plugins.01-01-2026-00-00-1.log", Duration.ofDays(40))
        val youngPlugins = aged("plugins.12-01-2026-00-00-1.log", Duration.ofDays(1))
        val olderNaming = aged("serverpackcreator.log.1", Duration.ofDays(40))
        val unrelated = aged("notes.txt", Duration.ofDays(40))

        withShippedLogging(rollAt = "16 KB") { context ->
            logPast(context, "de.griefed.serverpackcreator.app.gui.SomeWindow", 64 * 1024)
            logPast(context, "PluginsLogger", 64 * 1024)
            eventually("the rollover did not delete the old archives") {
                !oldApplication.exists() && !oldDateOnly.exists() && !oldPlugins.exists()
            }
        }

        for (kept in listOf(youngApplication, youngPlugins, olderNaming, unrelated)) {
            Assertions.assertTrue(kept.exists(), "${kept.name} was deleted")
        }
    }

    /** Every application mode logs to serverpackcreator.log as before, and plugins to plugins.log under both names. */
    @Test
    fun everyModeAndThePluginsStillLogWhereTheyDid() {
        val modes = listOf("app.gui.Main", "app.cli.Main", "app.web.Main", "api.Main").map { "de.griefed.serverpackcreator.$it" }

        val errors = withShippedLogging { context ->
            modes.forEach { name -> context.getLogger(name).info("marker from $name") }
            listOf("PluginsLogger", "AddonsLogger").forEach { name -> context.getLogger(name).info("marker from $name") }
        }

        Assertions.assertEquals(emptyList<String>(), errors, "log4j reported configuration errors")
        val application = File(logs, "serverpackcreator.log").readText()
        val plugins = File(logs, "plugins.log").readText()
        modes.forEach { name -> Assertions.assertTrue(application.contains("marker from $name"), "$name is missing from serverpackcreator.log") }
        listOf("PluginsLogger", "AddonsLogger").forEach { name ->
            Assertions.assertTrue(plugins.contains("marker from $name"), "$name is missing from plugins.log")
            Assertions.assertFalse(application.contains("marker from $name"), "$name reached serverpackcreator.log")
        }
    }
}
