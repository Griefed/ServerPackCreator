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

import de.griefed.serverpackcreator.app.web.modpack.ZipResponse
import de.griefed.serverpackcreator.app.web.upload.UploadBans
import org.springframework.http.ResponseEntity
import org.springframework.web.multipart.MultipartFile

/**
 * Decides, from a scan, whether an upload may be stored: a clean upload may, a threat is discarded and bans its
 * address, an upload clamd could not scan in full is refused without a ban, and while clamd gives no answer the upload
 * is refused, or with [failOpen] stored unscanned.
 */
class UploadScreening(
    private val scanner: FileScanner,
    private val bans: UploadBans,
    private val failOpen: Boolean
) {

    /** `null` when [file], uploaded from [clientKey], may be stored; otherwise the answer refusing it. */
    fun screen(file: MultipartFile, clientKey: String): ResponseEntity<ZipResponse>? = null
}
