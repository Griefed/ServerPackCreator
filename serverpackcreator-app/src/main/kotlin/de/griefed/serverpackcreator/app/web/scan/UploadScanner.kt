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

import org.springframework.core.io.InputStreamSource
import java.io.IOException
import java.time.Duration
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/** Scans one upload, read from the request's part or from the file it waits in. */
fun interface FileScanner {
    /** What scanning [upload] found. */
    fun scan(upload: InputStreamSource): ScanOutcome
}

/**
 * Scans an upload with clamd, streaming it as it is read. At most [maxConcurrent] scans run at once, which
 * must not exceed clamd's `MaxThreads`; a scan that cannot start within [slotWait] is [ScanOutcome.Unavailable].
 */
class UploadScanner(
    /** Whether uploads are scanned at all; a disabled scanner reports every upload clean without contacting clamd. */
    val enabled: Boolean,
    private val client: ClamdClient,
    private val maxConcurrent: Int,
    private val slotWait: Duration
) : FileScanner {
    private val slots = Semaphore(maxConcurrent, true)

    override fun scan(upload: InputStreamSource): ScanOutcome {
        if (!enabled) {
            return ScanOutcome.Clean
        }
        val started = try {
            slots.tryAcquire(slotWait.toMillis(), TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return ScanOutcome.Unavailable("interrupted while waiting for a free scan")
        }
        if (!started) {
            return ScanOutcome.Unavailable("all $maxConcurrent scans are busy")
        }
        try {
            return upload.inputStream.use { stream -> ScanOutcome.of(client.scan(stream)) }
        } catch (ex: IOException) {
            return ScanOutcome.Unavailable(ex.message ?: ex.javaClass.simpleName)
        } finally {
            slots.release()
        }
    }
}
