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

import java.io.InputStream
import java.time.Duration

/**
 * clamd's `INSTREAM` command over TCP: `zINSTREAM\0`, the stream in chunks each prefixed by its length as four
 * big-endian bytes, a zero length, then a NUL-terminated reply. The whole exchange is bounded by [timeout]: the socket is
 * closed when it runs out, which also ends a write clamd stopped reading.
 */
class ClamdClient(
    private val host: String,
    private val port: Int,
    private val timeout: Duration
) {

    /** clamd's reply to [input], without the NUL that ends it, for example `stream: OK`. */
    fun scan(input: InputStream): String = ""

    /** Whether clamd answers `PING` with `PONG` within [timeout]. */
    fun ping(): Boolean = false

    /** How the stream is cut up. */
    companion object {
        /** The most bytes one chunk carries, and so the most the client holds of an upload at once. */
        const val CHUNK_BYTES = 64 * 1024
    }
}
