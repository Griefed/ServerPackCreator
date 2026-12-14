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
 * end, or no answer at all.
 */
sealed interface ScanOutcome {

    /** clamd scanned the upload in full and found nothing. */
    data object Clean : ScanOutcome

    /** clamd matched a signature, named by [signature]. */
    data class Threat(val signature: String) : ScanOutcome

    /** clamd could not scan the upload in full: it is too large, too deep or encrypted. [reason] is clamd's word for it. */
    data class NotScannable(val reason: String) : ScanOutcome

    /**
     * clamd began its verdict about the stream and the connection ended before the verdict did, so it may have been naming
     * a threat. Refused as [Unavailable] is, but never let through by fail-open. [reason] says how much arrived.
     */
    data class IncompleteVerdict(val reason: String) : ScanOutcome

    /** clamd gave no usable answer: refused, timed out or replied with something else. [reason] says which. */
    data class Unavailable(val reason: String) : ScanOutcome

    /** Reading clamd's replies. */
    companion object {
        private val MATCH = Regex("^stream: (\\S.*) FOUND$")

        /** How clamd begins every verdict about an `INSTREAM`, clean, infected or failed. */
        private const val VERDICT_PREFIX = "stream:"

        /** The most characters of an unexpected reply's escaped text that its reason carries. */
        private const val LOGGED_REPLY_CHARS = 256

        /**
         * [text] as one quoted log line: printable ASCII as it is, a backslash doubled, CR, LF and tab as `\r`, `\n` and
         * `\t`, every other character as `\uXXXX`. It is cut between two escapes once it would pass [LOGGED_REPLY_CHARS],
         * and followed by the reply's length in bytes, one per character, since replies are read as US-ASCII.
         */
        private fun loggable(text: String): String {
            val escaped = StringBuilder()
            var cut = false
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
                    cut = true
                    break
                }
                escaped.append(unit)
            }
            return "'$escaped'${if (cut) "..." else ""} (${text.length} bytes)"
        }

        /**
         * The outcome clamd's [reply] to an `INSTREAM` means, read from its text whether or not it arrived complete. A
         * `Heuristics.*` name is clamd reporting what it could not scan in full (with `AlertExceedsMax` and
         * `AlertEncrypted` on), never a signature. A cut-off reply that had begun a verdict about the stream, and is
         * neither the clean verdict nor a whole `FOUND` or `ERROR` line, is an [IncompleteVerdict]. Any other unexpected
         * reply that was cut off is named by its length alone, because its bytes are whatever answered on clamd's port; a
         * complete one is clamd's own diagnostic and is kept, made safe for the log by [loggable].
         */
        fun of(reply: ClamdReply): ScanOutcome {
            val text = reply.text
            if (text == "stream: OK") {
                return Clean
            }
            val match = MATCH.matchEntire(text)
            if (match != null) {
                val name = match.groupValues[1]
                return if (name.startsWith("Heuristics.")) NotScannable(name) else Threat(name)
            }
            if (text.endsWith(" ERROR") && text.contains("size limit exceeded")) {
                return NotScannable(text)
            }
            if (!reply.complete && text.startsWith(VERDICT_PREFIX) && !text.endsWith(" ERROR")) {
                return IncompleteVerdict("a verdict cut off after ${text.length} bytes, before its end")
            }
            return Unavailable(
                if (reply.complete) "unexpected reply: ${loggable(text)}" else "a reply cut off after ${text.length} bytes, before its NUL"
            )
        }
    }
}
