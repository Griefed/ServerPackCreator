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
package de.griefed.serverpackcreator.app.web.crosssite

import com.fasterxml.jackson.databind.ObjectMapper
import de.griefed.serverpackcreator.app.web.EarlyRefusal
import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceFilter
import de.griefed.serverpackcreator.app.web.modpack.ModPackStatus
import de.griefed.serverpackcreator.app.web.modpack.UploadRejection
import de.griefed.serverpackcreator.app.web.modpack.ZipResponse
import jakarta.servlet.Filter
import jakarta.servlet.FilterChain
import jakarta.servlet.ServletRequest
import jakarta.servlet.ServletResponse
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus

/**
 * Refuses a browser's write from another site: a `POST` to an upload, a generation or a vote whose `Sec-Fetch-Site` says
 * `cross-site` is answered 403 before its body or parameters are read, through [EarlyRefusal]. Without it, any page could
 * make its visitors' browsers spend their addresses' upload allowance, ban them with a threat or queue generations.
 *
 * The browser sets that header and no page can, so it is the whole decision: no forwarded header, origin or address is
 * read. A request without it, from a client outside a browser or an old browser, passes, as does one the header marks
 * `same-origin`, `same-site` or `none`, and so does a value that is none of the four tokens, since only a client the
 * header cannot constrain sends one. Reads stay open to every site.
 *
 * A browser sends the header only to a potentially trustworthy URL, HTTPS or `localhost`, so an instance browsers reach
 * over plain HTTP refuses nothing. HTTPS ended at a reverse proxy counts, since the browser sees an HTTPS URL.
 */
class CrossSiteWriteFilter(private val objectMapper: ObjectMapper) : Filter {

    override fun doFilter(request: ServletRequest, response: ServletResponse, chain: FilterChain) {
        if (request is HttpServletRequest && response is HttpServletResponse && isWrite(request) && isCrossSite(request)) {
            EarlyRefusal.write(response, objectMapper, STATUS, null, body())
            return
        }
        chain.doFilter(request, response)
    }

    private fun isWrite(request: HttpServletRequest): Boolean {
        if (request.method != HttpMethod.POST.name()) {
            return false
        }
        val path = EarlyRefusal.pathOf(request)
        return path in WRITE_PATHS || path.startsWith(VOTE_PATH_PREFIX)
    }

    private fun isCrossSite(request: HttpServletRequest): Boolean =
        request.getHeaders(FETCH_SITE_HEADER).asSequence()
            .flatMap { value -> value.split(',').asSequence() }
            .any { token -> token.trim().equals(CROSS_SITE, ignoreCase = true) }

    /** Where the filter runs, what it guards, and its refusal. */
    companion object {
        /** Ahead of the maintenance gate and the upload limit, so a refused write costs no slot and is told no wait. */
        const val ORDER = MaintenanceFilter.ORDER - 1

        /** The status of a refused cross-site write. No `Retry-After`: no wait would change it. */
        val STATUS: HttpStatus = HttpStatus.FORBIDDEN

        /** The fetch-metadata header a browser sets on every request, saying how the requesting page relates to the target. */
        const val FETCH_SITE_HEADER = "Sec-Fetch-Site"

        private const val CROSS_SITE = "cross-site"

        /** The write routes with a fixed path: an upload and a generation request. */
        private val WRITE_PATHS = setOf("/api/v2/modpacks/upload", "/api/v2/modpacks/generate")

        /** The vote route, whose path carries the server pack and the vote. */
        private const val VOTE_PATH_PREFIX = "/api/v2/serverpacks/vote/"

        /** The body of a refused cross-site write. */
        fun body(): ZipResponse = ZipResponse(
            message = "A write sent by a page on another website is not accepted. Use ServerPackCreator's own page, or " +
                    "call the API from outside a browser.",
            success = false,
            modPackId = null,
            runConfigId = null,
            serverPackId = null,
            status = ModPackStatus.ERROR,
            rejection = UploadRejection.CROSS_SITE
        )
    }
}
