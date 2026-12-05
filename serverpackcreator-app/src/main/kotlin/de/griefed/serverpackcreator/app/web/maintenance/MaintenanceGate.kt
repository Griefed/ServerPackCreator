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
package de.griefed.serverpackcreator.app.web.maintenance

import org.springframework.stereotype.Component
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * The one gate every maintenance task closes while it runs.
 *
 * Work that must not overlap maintenance (an upload's or a generation request's writes, a cleanup schedule) runs only
 * while the gate is open, and closing it waits, within a bound, for work already inside to leave. A request that
 * arrives while it is closed is refused before its body is read, by [MaintenanceFilter].
 */
@Component
class MaintenanceGate {
    private val closed = AtomicBoolean(false)
    private val inside = AtomicInteger(0)
    private val lock = ReentrantLock()
    private val emptied = lock.newCondition()

    /** Whether maintenance is running. */
    val isClosed: Boolean get() = closed.get()

    /** Run [work] unless maintenance is running; `null` when it was refused. */
    fun <T : Any> runUnlessClosed(work: () -> T): T? {
        // Counted before the check, so a closer that saw nobody inside cannot miss work that slipped past the check.
        inside.incrementAndGet()
        try {
            if (closed.get()) {
                return null
            }
            return work()
        } finally {
            if (inside.decrementAndGet() == 0) {
                lock.withLock { emptied.signalAll() }
            }
        }
    }

    /**
     * Close the gate for [maintenance], waiting up to [drainTimeout] for work already inside, and reopen it afterwards.
     * [maintenance] learns whether everything left in time. `null` without running anything when another maintenance
     * task holds the gate, so two never overlap.
     */
    fun <T : Any> closeFor(drainTimeout: Duration, maintenance: (drained: Boolean) -> T): T? {
        if (!closed.compareAndSet(false, true)) {
            return null
        }
        try {
            return maintenance(awaitEmpty(drainTimeout))
        } finally {
            closed.set(false)
        }
    }

    private fun awaitEmpty(timeout: Duration): Boolean {
        var remaining = timeout.toNanos()
        lock.withLock {
            while (inside.get() > 0) {
                if (remaining <= 0) {
                    return false
                }
                remaining = emptied.awaitNanos(remaining)
            }
        }
        return true
    }
}
