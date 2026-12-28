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
package de.griefed.serverpackcreator.app.web.generation

import com.fasterxml.jackson.databind.ObjectMapper
import de.griefed.serverpackcreator.app.web.DatabaseAvailability
import de.griefed.serverpackcreator.app.web.EarlyRefusal
import de.griefed.serverpackcreator.app.web.modpack.ZipResponse
import de.griefed.serverpackcreator.app.web.task.QueueOccupancy
import de.griefed.serverpackcreator.app.web.upload.ClientKey
import de.griefed.serverpackcreator.app.web.upload.HourlyLimiter
import de.griefed.serverpackcreator.app.web.upload.SharedAddressWarning
import de.griefed.serverpackcreator.app.web.upload.UploadLimitFilter
import jakarta.servlet.Filter
import jakarta.servlet.FilterChain
import jakarta.servlet.ServletRequest
import jakarta.servlet.ServletResponse
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.apache.logging.log4j.kotlin.cachedLoggerOf
import org.springframework.http.HttpMethod

/**
 * Refuses a generation request while the queue is full, and then one whose client key has used up its hourly budget,
 * before its parameters are read. Only the limiter spends budget, so a request refused for a full queue costs none.
 *
 * The address is the container's resolved remote address, as for the upload limit, never a forwarded header read here.
 * Refusals are written through [EarlyRefusal], an unreachable database refuses rather than admits, and every other
 * request, like every admitted one, passes through unwrapped.
 */
class GenerationLimitFilter(
    /** The budget, readable so the wiring can be checked against the settings. */
    val limiter: HourlyLimiter,
    private val queue: QueueOccupancy,
    forwardedHeadersHandled: Boolean,
    private val objectMapper: ObjectMapper
) : Filter {
    private val sharedAddressWarning = SharedAddressWarning("Generation requests", forwardedHeadersHandled, log)

    override fun doFilter(request: ServletRequest, response: ServletResponse, chain: FilterChain) {
        if (request is HttpServletRequest && response is HttpServletResponse && isGeneration(request)) {
            if (queue.isFull()) {
                refuseForNow(response, GenerationLimitRefusal.queueFull())
                return
            }
            val remoteAddress = request.remoteAddr
            if (limiter.enabled) {
                sharedAddressWarning.check(remoteAddress)
            }
            val admission = try {
                limiter.admit(ClientKey.of(remoteAddress))
            } catch (ex: RuntimeException) {
                reportUncheckedLimit(ex)
                refuseForNow(response, GenerationLimitRefusal.unavailable())
                return
            }
            if (admission is HourlyLimiter.Admission.Rejected) {
                EarlyRefusal.write(
                    response,
                    objectMapper,
                    GenerationLimitRefusal.OVER_LIMIT_STATUS,
                    admission.retryAfterSeconds,
                    GenerationLimitRefusal.overLimit(limiter.hourlyLimit, admission.retryAfterSeconds)
                )
                return
            }
        }
        chain.doFilter(request, response)
    }

    /** Writes [body] as a 503 that may be retried in [GenerationLimitRefusal.RETRY_AFTER_SECONDS]. */
    private fun refuseForNow(response: HttpServletResponse, body: ZipResponse) {
        EarlyRefusal.write(
            response,
            objectMapper,
            GenerationLimitRefusal.UNAVAILABLE_STATUS,
            GenerationLimitRefusal.RETRY_AFTER_SECONDS,
            body
        )
    }

    private fun isGeneration(request: HttpServletRequest): Boolean =
        request.method == HttpMethod.POST.name() && EarlyRefusal.pathOf(request) == GENERATE_PATH

    private fun reportUncheckedLimit(ex: RuntimeException) {
        if (DatabaseAvailability.isUnreachable(ex)) {
            log.warn("Database not reachable, so the generation request's limit could not be checked. The request was refused.")
        } else {
            log.error("Could not check the generation request's limit. The request was refused.", ex)
        }
    }

    /** Where the filter sits and what it guards. */
    companion object {
        private val log by lazy { cachedLoggerOf(GenerationLimitFilter::class.java) }

        /**
         * Right behind [UploadLimitFilter], and so behind the cross-site refusal and the maintenance gate: a request any
         * of them refuses spends none of the budget.
         */
        const val ORDER = UploadLimitFilter.ORDER + 1

        /** The route whose requests are counted. */
        const val GENERATE_PATH = "/api/v2/modpacks/generate"
    }
}
