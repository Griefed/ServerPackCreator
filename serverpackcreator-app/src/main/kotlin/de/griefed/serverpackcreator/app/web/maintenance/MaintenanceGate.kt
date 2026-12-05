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

/**
 * The one gate every maintenance task closes while it runs.
 *
 * Work that must not overlap maintenance runs only while the gate is open, and closing it waits for work already
 * inside to leave.
 */
@Component
class MaintenanceGate {

    /** Whether maintenance is running. */
    val isClosed: Boolean get() = false

    /** Run [work] unless maintenance is running; `null` when it was refused. */
    fun <T : Any> runUnlessClosed(work: () -> T): T? = work()

    /**
     * Close the gate for [maintenance], waiting up to [drainTimeout] for work already inside, and reopen it afterwards.
     * `null` without running anything when another maintenance task holds the gate.
     */
    fun <T : Any> closeFor(drainTimeout: Duration, maintenance: (drained: Boolean) -> T): T? = maintenance(true)
}
