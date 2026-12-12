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
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Refuses an upload from a blacklisted address, then one from a banned address, and then one whose client key has used
 * up its hourly allowance, before the servlet container reads the body: `DispatcherServlet` parses a multipart body
 * before any interceptor or controller runs, and an upload may be gigabytes. Only the limiter uses a slot.
 *
 * The address is the container's resolved remote address, never a forwarded header read here, which anyone can send;
 * behind a reverse proxy the container's forwarded-header handling has to be on. Refusals are written through
 * [EarlyRefusal], an unreachable database refuses rather than admits, and every other request, like every admitted
 * upload, passes through unwrapped.
 */
class UploadLimitFilter(
    private val limiter: UploadLimiter,
    private val bans: UploadBans,
    private val forwardedHeadersHandled: Boolean,
    private val objectMapper: ObjectMapper
) : Filter {
    private val sharedAddressReported = AtomicBoolean(false)

    override fun doFilter(request: ServletRequest, response: ServletResponse, chain: FilterChain) {
        if (request is HttpServletRequest && response is HttpServletResponse && isUpload(request)) {
            val remoteAddress = request.remoteAddr
            if (limiter.enabled) {
                reportASharedAddress(remoteAddress)
            }
            val refused = try {
                refuseIfBlacklisted(remoteAddress, response) ||
                        refuseIfBanned(remoteAddress, response) ||
                        refuseIfOverTheLimit(ClientKey.of(remoteAddress), response)
            } catch (ex: RuntimeException) {
                reportUncheckedLimit(ex)
                EarlyRefusal.write(
                    response,
                    objectMapper,
                    UploadLimitRefusal.UNAVAILABLE_STATUS,
                    UploadLimitRefusal.UNAVAILABLE_RETRY_AFTER_SECONDS,
                    UploadLimitRefusal.unavailable()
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
        EarlyRefusal.write(
            response, objectMapper, UploadLimitRefusal.BLACKLISTED_STATUS, null, UploadLimitRefusal.blacklisted()
        )
        return true
    }

    /** Writes the ban's refusal when a ban holds [remoteAddress], and says whether it did. */
    private fun refuseIfBanned(remoteAddress: String, response: HttpServletResponse): Boolean {
        val until = bans.bannedUntil(remoteAddress) ?: return false
        val retryAfterSeconds = bans.secondsUntil(until)
        EarlyRefusal.write(
            response,
            objectMapper,
            UploadLimitRefusal.BANNED_STATUS,
            retryAfterSeconds,
            UploadLimitRefusal.banned(until, retryAfterSeconds)
        )
        return true
    }

    /** Admits an upload counting against [clientKey], or writes the limit's refusal and says it did. */
    private fun refuseIfOverTheLimit(clientKey: String, response: HttpServletResponse): Boolean {
        val admission = limiter.admit(clientKey) as? UploadLimiter.Admission.Rejected ?: return false
        EarlyRefusal.write(
            response,
            objectMapper,
            UploadLimitRefusal.OVER_LIMIT_STATUS,
            admission.retryAfterSeconds,
            UploadLimitRefusal.overLimit(limiter.hourlyLimit, admission.retryAfterSeconds)
        )
        return true
    }

    private fun isUpload(request: HttpServletRequest): Boolean =
        request.method == HttpMethod.POST.name() && EarlyRefusal.pathOf(request) == UPLOAD_PATH

    /**
     * Warns, once, that a loopback or private peer is counted while forwarded-header handling is off: behind a reverse
     * proxy every user arrives from the proxy's address, so all of them would share one limit.
     */
    private fun reportASharedAddress(remoteAddress: String) {
        if (!forwardedHeadersHandled && ClientKey.isLocal(remoteAddress) && sharedAddressReported.compareAndSet(false, true)) {
            log.warn(
                "Uploads are limited per client address, and $remoteAddress is a loopback or private address while " +
                        "forwarded-header handling is off. If ServerPackCreator runs behind a reverse proxy, all users " +
                        "may share one limit: set ${ForwardedHeaderHandling.STRATEGY_KEY} and make sure the container " +
                        "trusts the proxy. This warning is shown once."
            )
        }
    }

    private fun reportUncheckedLimit(ex: RuntimeException) {
        if (DatabaseAvailability.isUnreachable(ex)) {
            log.warn("Database not reachable, so the upload's ban and limit could not be checked. The upload was refused.")
        } else {
            log.error("Could not check the upload's ban and limit. The upload was refused.", ex)
        }
    }

    /** Where the filter sits and what it guards. */
    companion object {
        private val log by lazy { cachedLoggerOf(UploadLimitFilter::class.java) }

        /** Right behind [MaintenanceFilter]: an upload refused for maintenance must not use up a slot. */
        const val ORDER = MaintenanceFilter.ORDER + 1

        /** The route whose requests are counted. */
        const val UPLOAD_PATH = "/api/v2/modpacks/upload"
    }
}
