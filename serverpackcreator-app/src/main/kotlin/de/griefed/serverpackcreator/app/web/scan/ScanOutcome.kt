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
package de.griefed.serverpackcreator.app.web.scan

/**
 * What scanning an upload found: nothing, a threat, something clamd could not scan in full, a verdict cut off before its
 * end or in no known shape, or no answer at all.
 */
sealed interface ScanOutcome {

    /** clamd scanned the upload in full and found nothing. */
    data object Clean : ScanOutcome

    /** clamd matched a signature, named by [signature], which [of] escapes and caps for the log. */
    data class Threat(val signature: String) : ScanOutcome

    /**
     * clamd could not scan the upload in full: it is too large, too deep or encrypted. [reason] is clamd's word for it,
     * escaped and capped like a signature.
     */
    data class NotScannable(val reason: String) : ScanOutcome

    /**
     * clamd began its verdict about the stream and the connection ended before the verdict did, so it may have been naming
     * a threat. Refused as [Unavailable] is, but never let through by fail-open. [reason] says how much arrived.
     */
    data class IncompleteVerdict(val reason: String) : ScanOutcome

    /**
     * clamd's reply began a verdict about the stream and arrived whole, in no shape clamd answers in: neither the clean
     * verdict, a `FOUND` line nor an `ERROR` line. Something on its way changed it, and it may name a threat, so it is
     * refused as an [IncompleteVerdict] is. [reason] carries the reply, made safe for the log.
     */
    data class UnrecognisedVerdict(val reason: String) : ScanOutcome

    /** clamd gave no usable answer: refused, timed out or replied with something else. [reason] says which. */
    data class Unavailable(val reason: String) : ScanOutcome

    /** Reading clamd's replies. */
    companion object {
        private val MATCH = Regex("^stream: (\\S.*) FOUND$")

        /** How clamd begins every verdict about an `INSTREAM`, clean, infected or failed. */
        private const val VERDICT_PREFIX = "stream:"

        /** clamd's answer to a stream past its `StreamMaxLength`, which it sends before closing, so a reset can cut it off. */
        private const val SIZE_LIMIT_REPLY = "INSTREAM size limit exceeded. ERROR"

        /** The shortest cut-off start of [SIZE_LIMIT_REPLY] that can only be that answer. */
        private const val SIZE_LIMIT_PREFIX = "INSTREAM size"

        /** The most characters of a reply's escaped text that an outcome carries into the log. */
        private const val LOGGED_REPLY_CHARS = 256

        /**
         * [text] safe for one log line: printable ASCII as it is, a backslash doubled, CR, LF and tab as `\r`, `\n` and
         * `\t`, every other character as `\uXXXX`, cut between two escapes once it would pass [LOGGED_REPLY_CHARS]; and
         * whether it was cut.
         */
        private fun escape(text: String): Pair<String, Boolean> {
            val escaped = StringBuilder()
            for (character in text) {
                val unit = when (character) {
                    '\\' -> "\\\\"
                    '\r' -> "\\r"
                    '\n' -> "\\n"
                    '\t' -> "\\t"
                    in ' '..'~' -> character.toString()
                    else -> "\\u" + character.code.toString(16).padStart(4, '0')
                }
                if (escaped.length + unit.length > LOGGED_REPLY_CHARS) {
                    return escaped.toString() to true
                }
                escaped.append(unit)
            }
            return escaped.toString() to false
        }

        /** A name or line clamd's reply was recognised by, [escape]d, and marked with `...` where it was cut. */
        private fun printable(text: String): String = escape(text).let { (escaped, cut) -> if (cut) "$escaped..." else escaped }

        /**
         * An unexpected reply [text] as one quoted log line, [escape]d, followed by its length in bytes, one per character
         * since replies are read as US-ASCII.
         */
        private fun loggable(text: String): String =
            escape(text).let { (escaped, cut) -> "'$escaped'${if (cut) "..." else ""} (${text.length} bytes)" }

        /**
         * The outcome clamd's [reply] to an `INSTREAM` means, read from its text whether or not it arrived complete. A
         * `Heuristics.*` name is clamd reporting what it could not scan in full (with `AlertExceedsMax` and
         * `AlertEncrypted` on), never a signature, and so is the size limit's answer, even cut off after `INSTREAM size`.
         *
         * A reply that begins a verdict about the stream (`stream:`), or is cut off within those letters, and is neither
         * the clean verdict, a whole `FOUND` line nor an `ERROR` line may be naming a threat. Cut off, it is an
         * [IncompleteVerdict]; whole, an [UnrecognisedVerdict]. Any other reply is [Unavailable]. An `ERROR` line names a
         * failure, never a signature, so one that also says ` FOUND` is a verdict changed on its way; only the size limit's
         * answer, read first, stays [NotScannable].
         *
         * A cut-off reply is named by its length alone, because its bytes are whatever answered on clamd's port. A complete
         * one is clamd's own words and is kept, made safe for the log by [loggable]. A signature or the size limit's words
         * are logged too, made safe by [printable].
         */
        fun of(reply: ClamdReply): ScanOutcome {
            val text = reply.text
            if (text == "stream: OK") {
                return Clean
            }
            val match = MATCH.matchEntire(text)
            if (match != null) {
                val name = printable(match.groupValues[1])
                return if (name.startsWith("Heuristics.")) NotScannable(name) else Threat(name)
            }
            if (text.endsWith(" ERROR") && text.contains("size limit exceeded")) {
                return NotScannable(printable(text))
            }
            if (!reply.complete && text.length >= SIZE_LIMIT_PREFIX.length && SIZE_LIMIT_REPLY.startsWith(text)) {
                return NotScannable("INSTREAM size limit exceeded, cut off after ${text.length} bytes")
            }
            val beganAVerdict = text.startsWith(VERDICT_PREFIX) ||
                    (!reply.complete && text.isNotEmpty() && VERDICT_PREFIX.startsWith(text))
            val errorLine = text.endsWith(" ERROR") && !text.contains(" FOUND")
            if (beganAVerdict && !errorLine) {
                return if (reply.complete) {
                    UnrecognisedVerdict("a verdict in no known shape: ${loggable(text)}")
                } else {
                    IncompleteVerdict("a verdict cut off after ${text.length} bytes, before its end")
                }
            }
            return Unavailable(
                if (reply.complete) "unexpected reply: ${loggable(text)}" else "a reply cut off after ${text.length} bytes, before its NUL"
            )
        }
    }
}
