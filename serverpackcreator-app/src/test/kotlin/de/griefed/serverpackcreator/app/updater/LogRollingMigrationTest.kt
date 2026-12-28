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

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Moving a home's `log4j2.xml` to rolling by size and age, on the files ServerPackCreator actually shipped: 6.0.0's,
 * which rolled at 10 MB and kept five numbered archives, 9.1.0's, which rolled only at a start into date-named archives
 * it never deleted, and the 10.0.0 development file just before the change. Their `log-path` is absolute, as
 * `ApiProperties` writes it into a home. The target is the shipped file itself, read from the repository.
 */
class LogRollingMigrationTest {

    private val repositoryRoot: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .firstOrNull { File(it, ".gitignore").isFile && File(it, ".git").exists() }
        ?: File("..").absoluteFile

    private val homeLogPath = "<Property name=\"log-path\">/home/spc/.serverpackcreator/logs</Property>"

    /** The `log4j2.xml` 10.0.0 ships, with the `log-path` a home gets. */
    private val shipped: String = File(repositoryRoot, "serverpackcreator-api/src/main/resources/log4j2.xml").readText()
        .replace("<Property name=\"log-path\">logs</Property>", homeLogPath)

    private fun fixture(name: String): String =
        checkNotNull(javaClass.getResource("/migration/log4j2/$name")) { "no fixture $name" }.readText()

    private val sixZeroZero = fixture("log4j2-6.0.0.xml")
    private val nineOneZero = fixture("log4j2-9.1.0.xml")
    private val tenZeroZeroBefore = fixture("log4j2-10.0.0-before-size-and-age.xml")

    private val rollingFile = Regex("""<RollingFile\b.*?</RollingFile>""", RegexOption.DOT_MATCHES_ALL)
    private val indexComment = Regex("""[ \t]*<!-- The index tells apart[^>]*-->\r?\n""")

    /** [xml] with every appender's rolling, and the comment that explains it, replaced by placeholders. */
    private fun withoutRolling(xml: String): String = indexComment.replace(xml, "").let { text ->
        rollingFile.replace(text) { appender ->
            appender.value
                .replace(Regex("""filePattern="[^"]*""""), "filePattern=\"…\"")
                .replace(Regex("""<Policies>.*?</Policies>""", RegexOption.DOT_MATCHES_ALL), "<Policies>…</Policies>")
                .replace(Regex("""<DefaultRolloverStrategy\b[^>]*/>"""), "<Strategy/>")
                .replace(Regex("""<DefaultRolloverStrategy\b.*?</DefaultRolloverStrategy>""", RegexOption.DOT_MATCHES_ALL), "<Strategy/>")
        }
    }

    /** Each appender's name with its rolling, whitespace between tags removed, to compare two files' rolling. */
    private fun rolling(xml: String): Map<String, String> = rollingFile.findAll(indexComment.replace(xml, "")).associate { appender ->
        val name = checkNotNull(Regex("""name="([^"]*)"""").find(appender.value)).groupValues[1]
        val pattern = checkNotNull(Regex("""filePattern="([^"]*)"""").find(appender.value)).groupValues[1]
        val rest = appender.value.substringAfter("</PatternLayout>")
            .replace(Regex(""">\s+<"""), "><").replace(Regex("""\s*/>"""), "/>").trim()
        name to "$pattern $rest"
    }

    @Test
    fun theDevelopmentFileBeforeTheChangeBecomesTheShippedFileByteForByte() {
        val outcome = LogRollingMigration.migrate(tenZeroZeroBefore)

        assertEquals(shipped, outcome.migrated)
        assertEquals(listOf("ApplicationLogger", "PluginsLogger"), outcome.moved)
        assertEquals(emptyList<String>(), outcome.customised)
        assertTrue(outcome.readable)
    }

    /** Every file ServerPackCreator shipped changes in its rolling alone, and then rolls exactly as 10.0.0 ships. */
    @Test
    fun aShippedFileFromEarlierReleasesChangesOnlyInItsRolling() {
        for ((release, content) in listOf("6.0.0" to sixZeroZero, "9.1.0" to nineOneZero)) {
            val migrated = checkNotNull(LogRollingMigration.migrate(content).migrated) { "$release was not migrated" }

            assertEquals(withoutRolling(content), withoutRolling(migrated), "$release changed beyond its rolling")
            assertEquals(rolling(shipped), rolling(migrated), "$release does not roll as 10.0.0 ships")
        }
    }

    @Test
    fun migratingAgainChangesNothing() {
        for (content in listOf(sixZeroZero, nineOneZero, tenZeroZeroBefore)) {
            val once = checkNotNull(LogRollingMigration.migrate(content).migrated)

            val again = LogRollingMigration.migrate(once)

            assertNull(again.migrated)
            assertEquals(emptyList<String>(), again.moved + again.customised)
        }
    }

    @Test
    fun theShippedFileIsLeftAsItIs() {
        val outcome = LogRollingMigration.migrate(shipped)

        assertNull(outcome.migrated)
        assertEquals(emptyList<String>(), outcome.moved + outcome.customised)
    }

    /** An appender of ServerPackCreator's whose rolling was changed by hand keeps it, and is named; the other moves. */
    @Test
    fun aRollingChangedByHandIsLeftAsItIsAndNamed() {
        val customised = nineOneZero.replaceFirst("""<DefaultRolloverStrategy max="5" />""", """<DefaultRolloverStrategy max="10" />""")

        val outcome = LogRollingMigration.migrate(customised)

        val migrated = checkNotNull(outcome.migrated)
        assertEquals(listOf("PluginsLogger"), outcome.moved)
        assertEquals(listOf("ApplicationLogger"), outcome.customised)
        assertTrue(migrated.contains("""filePattern="${'$'}{archive}/serverpackcreator.%d{MM-dd-yyyy-HH-mm}.log""""))
        assertTrue(migrated.contains("""<DefaultRolloverStrategy max="10" />"""), "the hand-made strategy is gone")
        assertEquals(rolling(shipped)["PluginsLogger"], rolling(migrated)["PluginsLogger"])
    }

    /** An appender of the user's own is neither moved nor named, even in the shape ServerPackCreator once shipped. */
    @Test
    fun anAppenderOfTheUsersOwnIsLeftAsItIsAndNotNamed() {
        val own = checkNotNull(rollingFile.find(sixZeroZero)).value.replace("name=\"ApplicationLogger\"", "name=\"MyLogger\"")
        val withOwn = shipped.replace("  </Appenders>", "    $own\n  </Appenders>")

        val outcome = LogRollingMigration.migrate(withOwn)

        assertNull(outcome.migrated)
        assertEquals(emptyList<String>(), outcome.moved + outcome.customised)
    }

    @Test
    fun aFileThatIsNoWellFormedXmlIsLeftAsItIs() {
        val truncated = nineOneZero.substringBefore("</Appenders>")
        val withDoctype = nineOneZero.replaceFirst(
            "<Configuration", "<!DOCTYPE c [<!ENTITY x SYSTEM \"file:///etc/hosts\">]>\n<Configuration"
        )
        for (content in listOf(truncated, withDoctype, "")) {
            val outcome = LogRollingMigration.migrate(content)

            assertNull(outcome.migrated)
            assertFalse(outcome.readable)
        }
    }

    @Test
    fun windowsLineEndingsAreKept() {
        val crlf = nineOneZero.replace("\n", "\r\n")

        val migrated = checkNotNull(LogRollingMigration.migrate(crlf).migrated)

        assertFalse(Regex("(?<!\r)\n").containsMatchIn(migrated), "a line ends in a bare LF")
        assertEquals(shipped.replace("\n", "\r\n").let(::rolling), rolling(migrated))
    }

    /** An appender inside a comment is no appender: it stays commented out and unchanged, and the live one moves. */
    @Test
    fun anAppenderInsideACommentIsLeftAsItIs() {
        val plugins = rollingFile.findAll(nineOneZero).first { it.value.contains("name=\"PluginsLogger\"") }.value
        val commented = nineOneZero.replace(plugins, "<!-- $plugins -->")

        val outcome = LogRollingMigration.migrate(commented)

        val migrated = checkNotNull(outcome.migrated)
        assertEquals(listOf("ApplicationLogger"), outcome.moved)
        assertTrue(migrated.contains("<!-- $plugins -->"), "the commented-out appender changed")
    }

    /** The shipped shapes are recognised however their tags are spaced, and the result keeps that spacing elsewhere. */
    @Test
    fun aShippedShapeWrittenCompactlyIsMovedToo() {
        val compact = nineOneZero
            .replace(Regex("""<Policies>\s*<OnStartupTriggeringPolicy />\s*</Policies>"""), "<Policies><OnStartupTriggeringPolicy/></Policies>")
            .replace("""<DefaultRolloverStrategy max="5" />""", """<DefaultRolloverStrategy max="5"/>""")

        val outcome = LogRollingMigration.migrate(compact)

        val migrated = checkNotNull(outcome.migrated)
        assertEquals(listOf("ApplicationLogger", "PluginsLogger"), outcome.moved)
        assertEquals(rolling(shipped), rolling(migrated))
        assertEquals(withoutRolling(compact), withoutRolling(migrated))
    }
}
