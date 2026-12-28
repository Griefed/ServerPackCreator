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
package de.griefed.serverpackcreator.app.web.upload

import com.fasterxml.jackson.databind.ObjectMapper
import de.griefed.serverpackcreator.app.web.DatabaseAvailability
import de.griefed.serverpackcreator.app.web.EarlyRefusal
import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceFilter
import jakarta.servlet.Filter
import jakarta.servlet.FilterChain
import jakarta.servlet.ServletRequest
import jakarta.servlet.ServletResponse
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.apache.logging.log4j.kotlin.cachedLoggerOf
import org.springframework.http.HttpMethod

/**
 * Refuses every request to the API from an address the blacklist names, and then from one a ban holds, before anything
 * reads the request: writes and reads alike, so no route gets around a ban. Open stay the routes that tell a client its
 * own standing, the upload allowance and an upload's progress, and a CORS preflight, so a page on another origin can
 * read the refusal that follows. The web app outside `/api/` stays open.
 *
 * The address is the container's resolved remote address, never a forwarded header read here. Refusals are written
 * through [EarlyRefusal]; a ban that cannot be checked refuses rather than admits, and every other request passes
 * through unwrapped.
 */
class AddressBanFilter(
    private val bans: UploadBans,
    private val objectMapper: ObjectMapper
) : Filter {

    override fun doFilter(request: ServletRequest, response: ServletResponse, chain: FilterChain) {
        if (request is HttpServletRequest && response is HttpServletResponse && isGuarded(request)) {
            val remoteAddress = request.remoteAddr
            val refused = try {
                refuseIfBlacklisted(remoteAddress, response) || refuseIfBanned(remoteAddress, response)
            } catch (ex: RuntimeException) {
                reportUncheckedBan(ex)
                EarlyRefusal.write(
                    response,
                    objectMapper,
                    AddressRefusal.UNAVAILABLE_STATUS,
                    AddressRefusal.UNAVAILABLE_RETRY_AFTER_SECONDS,
                    AddressRefusal.unavailable()
                )
                return
            }
            if (refused) {
                return
            }
        }
        chain.doFilter(request, response)
    }

    /** Writes the blacklist's refusal when the blacklist names [remoteAddress], and says whether it did. */
    private fun refuseIfBlacklisted(remoteAddress: String, response: HttpServletResponse): Boolean {
        if (!bans.blacklisted(remoteAddress)) {
            return false
        }
        EarlyRefusal.write(response, objectMapper, AddressRefusal.BLACKLISTED_STATUS, null, AddressRefusal.blacklisted())
        return true
    }

    /** Writes the ban's refusal when a ban holds [remoteAddress], and says whether it did. */
    private fun refuseIfBanned(remoteAddress: String, response: HttpServletResponse): Boolean {
        val until = bans.bannedUntil(remoteAddress) ?: return false
        val retryAfterSeconds = bans.secondsUntil(until)
        EarlyRefusal.write(
            response, objectMapper, AddressRefusal.BANNED_STATUS, retryAfterSeconds, AddressRefusal.banned(until, retryAfterSeconds)
        )
        return true
    }

    private fun isGuarded(request: HttpServletRequest): Boolean {
        val path = EarlyRefusal.pathOf(request)
        return path.startsWith(API_PREFIX) &&
                request.method != HttpMethod.OPTIONS.name() &&
                !(request.method == HttpMethod.GET.name() && (path == ALLOWANCE_PATH || UPLOAD_PROGRESS_PATH.matches(path)))
    }

    private fun reportUncheckedBan(ex: RuntimeException) {
        if (DatabaseAvailability.isUnreachable(ex)) {
            log.warn("Database not reachable, so the client's ban could not be checked. The request was refused.")
        } else {
            log.error("Could not check the client's ban. The request was refused.", ex)
        }
    }

    /** Where the filter sits and what it guards. */
    companion object {
        private val log by lazy { cachedLoggerOf(AddressBanFilter::class.java) }

        /**
         * Right behind [MaintenanceFilter], so maintenance answers first as it always did, and ahead of every limit, so
         * a refused address spends no budget.
         */
        const val ORDER = MaintenanceFilter.ORDER + 1

        /** What the filter guards: every route of the API. */
        const val API_PREFIX = "/api/"

        /** The route that tells a client how many uploads it has left, and until when a ban holds it. */
        const val ALLOWANCE_PATH = "/api/v2/modpacks/upload/allowance"

        /** The route that tells a client what its upload came to, the threat that banned it included. */
        val UPLOAD_PROGRESS_PATH = Regex("""/api/v2/modpacks/upload/[0-9a-f-]+""")
    }
}
