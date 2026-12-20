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

import org.apache.logging.log4j.kotlin.cachedLoggerOf
import org.springframework.core.io.InputStreamSource
import java.io.IOException
import java.time.Duration
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Scans one upload, read from the request's part or from the file it waits in. */
fun interface FileScanner {
    /** What scanning [upload] found. */
    fun scan(upload: InputStreamSource): ScanOutcome

    /** Checks, once, that clamd can take as many scans at once as this scanner runs; the default checks nothing. */
    fun checkCapacity() {}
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
    private val slotWait: Duration,
    /** Where a capacity warning goes; the scanner's log unless a test listens. */
    private val warn: (String) -> Unit = { message -> log.warn(message) }
) : FileScanner {
    private val slots = Semaphore(maxConcurrent, true)
    private val capacityChecked = AtomicBoolean(false)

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

    /**
     * Asks clamd's `STATS` once, the first time it is called, and warns when this scanner runs more scans at once than
     * clamd has threads. A clamd that cannot be asked, or names no maximum, is left unchecked.
     */
    override fun checkCapacity() {
        if (!enabled || !capacityChecked.compareAndSet(false, true)) {
            return
        }
        val maxThreads = try {
            ClamdClient.maxThreadsIn(client.stats().text)
        } catch (_: IOException) {
            null
        } ?: return
        if (maxConcurrent > maxThreads) {
            warn(
                "max-concurrent-scans is $maxConcurrent, but clamd runs at most $maxThreads scans at once (its " +
                    "MaxThreads). The scans beyond that wait inside clamd, and their waiting counts toward each " +
                    "scan's timeout. Set max-concurrent-scans to at most $maxThreads, or raise clamd's MaxThreads."
            )
        }
    }

    /** The scanner's logger. */
    companion object {
        private val log by lazy { cachedLoggerOf(UploadScanner::class.java) }
    }
}
