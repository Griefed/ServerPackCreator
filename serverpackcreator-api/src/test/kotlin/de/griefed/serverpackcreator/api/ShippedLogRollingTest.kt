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

import de.griefed.serverpackcreator.api.settings.PathsConfig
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
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import java.time.Duration
import java.time.Instant
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * The shipped logging configuration, which the GUI, the CLI and the webservice all run on: a log rolls over at its size
 * as well as at a start, into an archive named with an index, and that rollover deletes the archives older than 30 days
 * among its own and nothing else. Read from disk and started in a context of its own with only the log directory moved,
 * since `src/test/resources/log4j2.xml` shadows the shipped file on the test classpath. What depends on when a JVM
 * started, or on which `log4j2.xml` the classpath holds, runs in a JVM of its own.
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
            .replace(LOG_PATH, "<Property name=\"log-path\">${logs.absolutePath}</Property>")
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

    /**
     * The Preferences node every probe runs in: this JVM's own, or the probe's own where that would be the default node,
     * which a real installation remembers its home in. An IDE run without Gradle's node property is that case.
     */
    private val probeNode: String = ApiProperties.resolvePreferencesNode()
        .takeUnless { it == ApiProperties.DEFAULT_PREFERENCES_NODE } ?: "ServerPackCreator-test-probe"

    /** The shipped file with its log directory moved below [scratch], written there, as [withShippedLogging] runs it. */
    private fun adaptedShippedConfiguration(): File = File(scratch, "log4j2.xml").apply {
        writeText(shipped.readText().replace(LOG_PATH, "<Property name=\"log-path\">${logs.absolutePath}</Property>"))
    }

    /**
     * The output of [probe]'s `main`, run with [args] in a JVM of its own on [classpath], whose working directory and
     * ServerPackCreator home lie in [scratch]. It inherits this JVM's Preferences node, so it never reaches the node a
     * real installation remembers its home in.
     */
    private fun runProbe(probe: Class<*>, vararg args: String, classpath: String = System.getProperty("java.class.path")): String {
        val process = ProcessBuilder(
            listOf(
                ProcessHandle.current().info().command().orElseThrow(),
                "-cp", classpath,
                "-D${PathsConfig.HOME_DIRECTORY_KEY}=${File(scratch, "home").absolutePath}",
                "-D${ApiProperties.PREFERENCES_NODE_PROPERTY}=$probeNode",
                probe.name
            ) + args
        ).directory(scratch).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        Assertions.assertTrue(process.waitFor(120, TimeUnit.SECONDS), "the probe did not finish: $output")
        Assertions.assertEquals(0, process.exitValue(), output)
        return output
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

    /**
     * A live log written before ServerPackCreator started is rolled into an archive when logging starts, so each start
     * begins a fresh log. log4j compares the file's creation time, rounded to the second, with the JVM's start, so the
     * log is written before the JVM that starts the configuration, more than a second before.
     */
    @Test
    fun aLiveLogFromBeforeTheStartRollsWhenLoggingStarts() {
        val configuration = adaptedShippedConfiguration()
        val live = File(logs, "serverpackcreator.log").apply { writeText("from before this start\n") }
        val attributes = Files.readAttributes(live.toPath(), BasicFileAttributes::class.java)
        val written = maxOf(attributes.creationTime().toMillis(), attributes.lastModifiedTime().toMillis())
        while (System.currentTimeMillis() < written + 1_500) {
            Thread.sleep(100)
        }

        val output = runProbe(ShippedLoggingStartProbe::class.java, configuration.absolutePath)

        Assertions.assertTrue(output.contains(ShippedLoggingStartProbe.DONE), output)
        val archives = archive.listFiles().orEmpty().filter { Regex("""serverpackcreator\.\d{2}-\d{2}-\d{4}-\d{2}-\d{2}-\d+\.log""").matches(it.name) }
        Assertions.assertEquals(listOf("from before this start"), archives.map { it.readText().trim() }, "the archives: $archives")
        val now = live.readText()
        Assertions.assertTrue(now.contains("from this start") && !now.contains("from before this start"), "the live log: $now")
    }

    /**
     * A log last written more than 30 days ago is archived at the next start and deleted by that same rollover, since an
     * archive keeps its log's time, as HELP.md's "Log Files" says.
     */
    @Test
    fun aLogLastWrittenLongAgoIsArchivedAndDeletedAtTheNextStart() {
        val configuration = adaptedShippedConfiguration()
        val live = File(logs, "serverpackcreator.log").apply { writeText("from long before this start\n") }
        val attributes = Files.readAttributes(live.toPath(), BasicFileAttributes::class.java)
        val written = maxOf(attributes.creationTime().toMillis(), attributes.lastModifiedTime().toMillis())
        Files.setLastModifiedTime(live.toPath(), FileTime.from(Instant.now().minus(Duration.ofDays(40))))
        while (System.currentTimeMillis() < written + 1_500) {
            Thread.sleep(100)
        }

        val output = runProbe(ShippedLoggingStartProbe::class.java, configuration.absolutePath)

        Assertions.assertTrue(output.contains(ShippedLoggingStartProbe.DONE), output)
        val now = live.readText()
        Assertions.assertTrue(now.contains("from this start") && !now.contains("from long before"), "the live log: $now")
        Assertions.assertEquals(emptyList<String>(), archive.listFiles().orEmpty().map { it.name }, "the old log's archive was kept")
    }

    /**
     * The `log4j2.xml` ServerPackCreator writes into its home, which logging reads, is the shipped file with two values
     * set: the log directory, and ServerPackCreator's own log level, which `ApiProperties` stamps in at every start. Run
     * where the classpath holds the shipped file, as a release does, rather than the test one.
     */
    @Test
    fun theHomeCopyIsTheShippedFileWithOnlyItsLogDirectoryAndLevelSet() {
        val testResources = File(repositoryRoot, "serverpackcreator-api/build/resources/test").absoluteFile
        val classpath = System.getProperty("java.class.path").split(File.pathSeparator)
        val shippedClasspath = classpath.filterNot { entry -> File(entry).absoluteFile == testResources }
        Assertions.assertEquals(classpath.size - 1, shippedClasspath.size, "the test resources are not on the classpath once: $classpath")
        Assertions.assertEquals(1, shipped.readText().split(LOG_PATH).size - 1, "the shipped file names its log directory once")
        Assertions.assertEquals(1, LOG_LEVEL.findAll(shipped.readText()).count(), "the shipped file names its log level once")

        val output = runProbe(HomeLoggingConfigurationProbe::class.java, classpath = shippedClasspath.joinToString(File.pathSeparator))

        val written = File(output.lines().single { it.startsWith("log4jXml=") }.substringAfter('='))
        val logsDirectory = output.lines().single { it.startsWith("logs=") }.substringAfter('=')
        val level = output.lines().single { it.startsWith("level=") }.substringAfter('=')
        Assertions.assertNotEquals(ApiProperties.DEFAULT_PREFERENCES_NODE, probeNode)
        Assertions.assertEquals(
            probeNode, output.lines().single { it.startsWith("node=") }.substringAfter('='),
            "the probe's ApiProperties used another Preferences node than the one it was given"
        )
        Assertions.assertEquals(File(scratch, "home/logs").canonicalFile, File(logsDirectory).canonicalFile)
        Assertions.assertEquals(
            shipped.readText()
                .replace(LOG_PATH, "<Property name=\"log-path\">$logsDirectory</Property>")
                .replace(LOG_LEVEL, "<Property name=\"log-level-spc\">${level.uppercase()}</Property>"),
            written.readText()
        )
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

    private companion object {
        /** How the shipped file names its log directory, which `ApiProperties` moves in the home's copy. */
        const val LOG_PATH = "<Property name=\"log-path\">logs</Property>"

        /** ServerPackCreator's own log level in a logging configuration, which `ApiProperties` stamps into the home's copy. */
        val LOG_LEVEL = Regex("<Property name=\"log-level-spc\">.*</Property>")
    }
}

/** Starts the logging configuration at the path it is given in a context of its own, logs a line, and stops it. */
object ShippedLoggingStartProbe {
    /** What the probe prints once the context has stopped. */
    const val DONE = "logging started and stopped"

    @JvmStatic
    fun main(args: Array<String>) {
        val configuration = File(args.single())
        val context = LoggerContext("shipped-logging-start")
        context.start(XmlConfiguration(context, ConfigurationSource(configuration.inputStream(), configuration)))
        context.getLogger("de.griefed.serverpackcreator.app.gui.Main").info("from this start")
        context.stop()
        println(DONE)
        exitProcess(0)
    }
}

/** Constructs [ApiProperties] in the home its JVM names, and prints where it wrote the logging configuration, and how. */
object HomeLoggingConfigurationProbe {
    @JvmStatic
    fun main(args: Array<String>) {
        val properties = ApiProperties()
        println("log4jXml=${properties.log4jXml.absolutePath}")
        println("logs=${properties.logsDirectory.absolutePath}")
        println("level=${properties.logLevel}")
        println("node=${ApiProperties.resolvePreferencesNode()}")
        exitProcess(0)
    }
}
