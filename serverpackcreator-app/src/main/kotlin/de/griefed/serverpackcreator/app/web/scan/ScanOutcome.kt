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

/** What scanning an upload found: nothing, a threat, something clamd could not scan in full, or no answer at all. */
sealed interface ScanOutcome {

    /** clamd scanned the upload in full and found nothing. */
    data object Clean : ScanOutcome

    /** clamd matched a signature, named by [signature]. */
    data class Threat(val signature: String) : ScanOutcome

    /** clamd could not scan the upload in full: it is too large, too deep or encrypted. [reason] is clamd's word for it. */
    data class NotScannable(val reason: String) : ScanOutcome

    /** clamd gave no usable answer: refused, timed out or replied with something else. [reason] says which. */
    data class Unavailable(val reason: String) : ScanOutcome

    /** Reading clamd's replies. */
    companion object {
        private val MATCH = Regex("^stream: (\\S.*) FOUND$")

        /**
         * The outcome clamd's [reply] to an `INSTREAM` means, read from its text whether or not it arrived complete. A
         * `Heuristics.*` name is clamd reporting what it could not scan in full (with `AlertExceedsMax` and
         * `AlertEncrypted` on), never a signature. An unexpected reply that was cut off is named by its length alone,
         * because its bytes are whatever answered on clamd's port.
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
            return Unavailable(
                if (reply.complete) "unexpected reply: '$text'" else "a reply cut off after ${text.length} bytes, before its NUL"
            )
        }
    }
}
