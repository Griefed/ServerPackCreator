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
package de.griefed.serverpackcreator.app.web

import org.springframework.http.ContentDisposition
import java.nio.charset.StandardCharsets

/**
 * The `Content-Disposition` an archive download route answers with. A plain ASCII name is written as a quoted
 * `filename`; any other name additionally as RFC 5987's `filename*=UTF-8''…`, behind an ASCII fallback, because
 * Tomcat writes headers as ISO-8859-1 and drops a header it cannot encode, leaving the browser to name the file
 * after the URL.
 */
object DownloadDisposition {

    /** The attachment header for an archive offered under [fileName]. */
    fun attachment(fileName: String): String {
        val builder = ContentDisposition.attachment()
        val isPlainAscii = fileName.all { it.code in 0x20..0x7E }
        return if (isPlainAscii) {
            builder.filename(fileName)
        } else {
            builder.filename(fileName, StandardCharsets.UTF_8)
        }.build().toString()
    }
}
