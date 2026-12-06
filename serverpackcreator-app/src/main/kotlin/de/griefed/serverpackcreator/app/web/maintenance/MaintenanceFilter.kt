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

import com.fasterxml.jackson.databind.ObjectMapper
import de.griefed.serverpackcreator.app.web.EarlyRefusal
import jakarta.servlet.Filter
import jakarta.servlet.FilterChain
import jakarta.servlet.ServletRequest
import jakarta.servlet.ServletResponse
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.core.Ordered
import org.springframework.http.HttpMethod

/**
 * Refuses an upload or a generation request while maintenance runs, before the servlet container reads its body.
 *
 * It writes the refusal itself through [EarlyRefusal]: status, `Retry-After` and [MaintenanceRefusal]'s body. Every other
 * request, and every request while the gate is open, passes through unwrapped: the download routes stream through this
 * response.
 */
class MaintenanceFilter(
    private val gate: MaintenanceGate,
    private val objectMapper: ObjectMapper
) : Filter {

    override fun doFilter(request: ServletRequest, response: ServletResponse, chain: FilterChain) {
        if (gate.isClosed && request is HttpServletRequest && response is HttpServletResponse && isGuarded(request)) {
            EarlyRefusal.write(
                response,
                objectMapper,
                MaintenanceRefusal.STATUS,
                MaintenanceRefusal.RETRY_AFTER_SECONDS,
                MaintenanceRefusal.body()
            )
            return
        }
        chain.doFilter(request, response)
    }

    private fun isGuarded(request: HttpServletRequest): Boolean =
        request.method == HttpMethod.POST.name() && EarlyRefusal.pathOf(request) in GUARDED_PATHS

    companion object {
        /** Ahead of every filter that could read request parameters, and so the body. */
        const val ORDER = Ordered.HIGHEST_PRECEDENCE + 1

        /** The routes whose requests write: an upload and a generation request. */
        val GUARDED_PATHS = setOf("/api/v2/modpacks/upload", "/api/v2/modpacks/generate")
    }
}
