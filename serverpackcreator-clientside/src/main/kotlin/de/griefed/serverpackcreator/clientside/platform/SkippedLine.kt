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
package de.griefed.serverpackcreator.clientside.platform

/**
 * A Minecraft version-line the line policy chose that no grind could boot, and the reason in words a maintainer can
 * act on. Shared by selection, which finds it, and the report, which shows it.
 */
data class SkippedLine(
    /** The version-line, as `BootCandidateSelector.minecraftLine` spells it. */
    val minecraftLine: String,
    /** Why nothing could be booted on it. */
    val reason: String
) {
    companion object {
        private val CONTROL = Regex("\\p{Cntrl}")
        private val WHITESPACE = Regex("\\s+")

        /**
         * A skipped line whose texts are one printable line each: whitespace runs, line breaks included, become one
         * space, and other control characters are dropped.
         */
        fun of(minecraftLine: String, reason: String) = SkippedLine(singleLine(minecraftLine), singleLine(reason))

        private fun singleLine(text: String): String =
            text.replace(WHITESPACE, " ").replace(CONTROL, "").trim()
    }
}
