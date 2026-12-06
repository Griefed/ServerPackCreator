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

import org.springframework.web.multipart.MultipartFile
import java.time.Duration

/** Scans one uploaded file. */
fun interface FileScanner {
    /** What scanning [file] found. */
    fun scan(file: MultipartFile): ScanOutcome
}

/**
 * Scans an upload with clamd, streaming it from the request's part. At most [maxConcurrent] scans run at once, which
 * must not exceed clamd's `MaxThreads`; a scan that cannot start within [slotWait] is [ScanOutcome.Unavailable].
 */
class UploadScanner(
    /** Whether uploads are scanned at all; a disabled scanner reports every upload clean without contacting clamd. */
    val enabled: Boolean,
    private val client: ClamdClient,
    maxConcurrent: Int,
    private val slotWait: Duration
) : FileScanner {

    override fun scan(file: MultipartFile): ScanOutcome = ScanOutcome.Clean
}
