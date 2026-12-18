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

import org.xml.sax.ErrorHandler
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.SAXParseException
import java.io.IOException
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.parsers.ParserConfigurationException

/**
 * Moves a home's `log4j2.xml` from the rolling earlier releases shipped to the rolling 10.0.0 ships: a rollover at every
 * start and at 50 MB, into indexed archives, each rollover deleting that log's archives older than 30 days. Only
 * ServerPackCreator's own appenders move, and only while their rolling is exactly a shape an earlier release wrote;
 * the file is edited where those parts are, so everything else in it stays as it was.
 */
internal object LogRollingMigration {

    /** What [migrate] did with a `log4j2.xml`. */
    data class Outcome(
        /** The edited file, or `null` when nothing in it changed. */
        val migrated: String?,
        /** The appenders moved to the new rolling, in the file's order. */
        val moved: List<String>,
        /** ServerPackCreator's appenders whose rolling matches nothing a release shipped, left as they are. */
        val customised: List<String>,
        /** Whether the file is well-formed XML; one that is not is left as it is. */
        val readable: Boolean
    )

    /** The appenders ServerPackCreator ships; any other is the user's own and is never touched. */
    private val shippedAppenders = setOf("ApplicationLogger", "PluginsLogger")

    private val comment = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val rollingFile = Regex("""<RollingFile\b[^>]*>.*?</RollingFile>""", RegexOption.DOT_MATCHES_ALL)
    private val nameAttribute = Regex("""\bname="([^"]*)"""")
    private val filePatternAttribute = Regex("""\bfilePattern="([^"]*)"""")
    private val policies = Regex("""<Policies>.*?</Policies>""", RegexOption.DOT_MATCHES_ALL)
    private val strategy = Regex(
        """<DefaultRolloverStrategy\b[^>]*?/>|<DefaultRolloverStrategy\b.*?</DefaultRolloverStrategy>""",
        RegexOption.DOT_MATCHES_ALL
    )
    private val onStartup = Regex("""<OnStartupTriggeringPolicy\b[^>]*/>""")
    private val tenMegabytes = Regex("""(<SizeBasedTriggeringPolicy\s+size=")10 MB(")""")

    /** 6.0.0 to 7.2.7: numbered archives, a rollover at a start and at 10 MB, five archives kept. */
    private val numberedPattern = Regex("""\$\{archive}/([A-Za-z0-9_-]+)\.log\.%i""")
    private const val NUMBERED_POLICIES = """<Policies><OnStartupTriggeringPolicy/><SizeBasedTriggeringPolicy size="10 MB"/></Policies>"""

    /** 7.2.8 to 9.x: archives named by the minute, a rollover only at a start, and `max` that bounds nothing. */
    private val datedPattern = Regex("""\$\{archive}/([A-Za-z0-9_-]+)\.%d\{MM-dd-yyyy-HH-mm}\.log""")
    private const val DATED_POLICIES = """<Policies><OnStartupTriggeringPolicy/></Policies>"""

    private const val OLD_STRATEGY = """<DefaultRolloverStrategy max="5"/>"""

    /** 10.0.0: archives named by the minute and an index, a rollover at a start and at 50 MB, deleted by age. */
    private val currentPattern = Regex("""\$\{archive}/([A-Za-z0-9_-]+)\.%d\{MM-dd-yyyy-HH-mm}-%i\.log""")
    private const val CURRENT_POLICIES = """<Policies><OnStartupTriggeringPolicy/><SizeBasedTriggeringPolicy size="50 MB"/></Policies>"""

    private const val INDEX_COMMENT =
        "<!-- The index tells apart the archives one minute's rollovers make; age, not count, decides how long they stay. -->"

    /** [log4j2Xml] with ServerPackCreator's appenders moved to the rolling 10.0.0 ships, and what was done. */
    fun migrate(log4j2Xml: String): Outcome {
        if (!isWellFormed(log4j2Xml)) {
            return Outcome(null, emptyList(), emptyList(), false)
        }
        val comments = comment.findAll(log4j2Xml).map { it.range }.toList()
        val lineEnd = if (log4j2Xml.contains("\r\n")) "\r\n" else "\n"
        val edits = mutableListOf<Pair<IntRange, String>>()
        val moved = mutableListOf<String>()
        val customised = mutableListOf<String>()
        for (appender in rollingFile.findAll(log4j2Xml)) {
            if (comments.any { range -> appender.range.first in range }) {
                continue
            }
            val name = nameAttribute.find(appender.value)?.groupValues?.get(1)
            if (name == null || name !in shippedAppenders) {
                continue
            }
            when (val shape = shapeOf(appender.value)) {
                Shape.Current -> Unit
                Shape.Unknown -> customised.add(name)
                is Shape.Shipped -> {
                    edits.addAll(editsFor(log4j2Xml, appender, shape, lineEnd))
                    moved.add(name)
                }
            }
        }
        if (edits.isEmpty()) {
            return Outcome(null, moved, customised, true)
        }
        val migrated = StringBuilder(log4j2Xml)
        for ((range, replacement) in edits.sortedByDescending { it.first.first }) {
            migrated.replace(range.first, range.last + 1, replacement)
        }
        check(isWellFormed(migrated.toString())) { "Moving the log rolling produced XML that is not well-formed." }
        return Outcome(migrated.toString(), moved, customised, true)
    }

    /** The rolling shapes an appender of ServerPackCreator's can have. */
    private sealed interface Shape {
        /** Already the rolling 10.0.0 ships. */
        data object Current : Shape

        /** Changed by hand, or never shipped. */
        data object Unknown : Shape

        /** A shape an earlier release shipped, for the log whose archives are named [baseName]. */
        data class Shipped(val baseName: String, val numbered: Boolean) : Shape
    }

    private fun shapeOf(appender: String): Shape {
        val pattern = filePatternAttribute.find(appender)?.groupValues?.get(1) ?: return Shape.Unknown
        val policy = policies.findAll(appender).singleOrNull()?.value?.let(::normalised) ?: return Shape.Unknown
        val rollover = strategy.findAll(appender).singleOrNull()?.value?.let(::normalised) ?: return Shape.Unknown
        currentPattern.matchEntire(pattern)?.let { current ->
            val baseName = current.groupValues[1]
            return if (policy == CURRENT_POLICIES && rollover == normalised(currentStrategy(baseName, null))) {
                Shape.Current
            } else {
                Shape.Unknown
            }
        }
        if (rollover != OLD_STRATEGY) {
            return Shape.Unknown
        }
        numberedPattern.matchEntire(pattern)?.let { numbered ->
            return if (policy == NUMBERED_POLICIES) Shape.Shipped(numbered.groupValues[1], numbered = true) else Shape.Unknown
        }
        datedPattern.matchEntire(pattern)?.let { dated ->
            return if (policy == DATED_POLICIES) Shape.Shipped(dated.groupValues[1], numbered = false) else Shape.Unknown
        }
        return Shape.Unknown
    }

    /** The edits that move [appender] of [file], in the file's coordinates: its archive name, triggers and strategy. */
    private fun editsFor(file: String, appender: MatchResult, shape: Shape.Shipped, lineEnd: String): List<Pair<IntRange, String>> {
        val start = appender.range.first
        val text = appender.value
        val edits = mutableListOf<Pair<IntRange, String>>()
        val pattern = checkNotNull(filePatternAttribute.find(text)?.groups?.get(1))
        edits.add(pattern.range.shift(start) to "${'$'}{archive}/${shape.baseName}.%d{MM-dd-yyyy-HH-mm}-%i.log")
        val policy = checkNotNull(policies.find(text))
        if (shape.numbered) {
            val size = checkNotNull(tenMegabytes.find(policy.value))
            edits.add(size.range.shift(start + policy.range.first) to "${size.groupValues[1]}50 MB${size.groupValues[2]}")
        } else {
            val trigger = checkNotNull(onStartup.find(policy.value))
            val triggerStart = start + policy.range.first + trigger.range.first
            val sizeTrigger = """<SizeBasedTriggeringPolicy size="50 MB" />"""
            val indent = indentBefore(file, triggerStart)
            val insertion = if (indent == null) sizeTrigger else lineEnd + indent + sizeTrigger
            val after = start + policy.range.first + trigger.range.last + 1
            edits.add(after until after to insertion)
        }
        val rollover = checkNotNull(strategy.find(text))
        val rolloverStart = start + rollover.range.first
        val indent = indentBefore(file, rolloverStart)
        edits.add(rollover.range.shift(start) to currentStrategy(shape.baseName, indent?.let { it to lineEnd }))
        return edits
    }

    /**
     * The strategy 10.0.0 ships for the log whose archives are named [baseName]: on lines of their own after the
     * comment that explains it when [layout] gives the indent and the line end, otherwise on one line.
     */
    private fun currentStrategy(baseName: String, layout: Pair<String, String>?): String {
        val lines = listOf(
            "<DefaultRolloverStrategy fileIndex=\"nomax\">",
            "  <Delete basePath=\"${'$'}{archive}\" maxDepth=\"1\">",
            "    <IfFileName glob=\"$baseName.*.log\">",
            "      <IfLastModified age=\"30d\" />",
            "    </IfFileName>",
            "  </Delete>",
            "</DefaultRolloverStrategy>"
        )
        if (layout == null) {
            return lines.joinToString("") { it.trim() }
        }
        val (indent, lineEnd) = layout
        return INDEX_COMMENT + lines.joinToString("") { line -> lineEnd + indent + line }
    }

    /** The whitespace a tag at [position] is indented by when it starts its line, otherwise `null`. */
    private fun indentBefore(text: String, position: Int): String? {
        val lineStart = text.lastIndexOf('\n', position - 1) + 1
        return text.substring(lineStart, position).takeIf { it.isBlank() }
    }

    private fun IntRange.shift(offset: Int): IntRange = (first + offset)..(last + offset)

    /** [xml] with the whitespace between and inside tags reduced, so two spellings of the same elements compare equal. */
    private fun normalised(xml: String): String =
        xml.replace(Regex(""">\s+<"""), "><").replace(Regex("""\s*/>"""), "/>").replace(Regex("""\s+"""), " ").trim()

    /** Whether [xml] parses as XML, refusing a document type declaration and so any entity it could bring in. */
    private fun isWellFormed(xml: String): Boolean {
        val factory = DocumentBuilderFactory.newInstance()
        val builder = try {
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            factory.isExpandEntityReferences = false
            factory.newDocumentBuilder()
        } catch (ex: ParserConfigurationException) {
            throw IllegalStateException("No XML parser that refuses a document type declaration is available.", ex)
        }
        builder.setErrorHandler(object : ErrorHandler {
            override fun warning(exception: SAXParseException) {}
            override fun error(exception: SAXParseException) = throw exception
            override fun fatalError(exception: SAXParseException) = throw exception
        })
        return try {
            builder.parse(InputSource(StringReader(xml)))
            true
        } catch (ex: SAXException) {
            false
        } catch (ex: IOException) {
            false
        }
    }
}
