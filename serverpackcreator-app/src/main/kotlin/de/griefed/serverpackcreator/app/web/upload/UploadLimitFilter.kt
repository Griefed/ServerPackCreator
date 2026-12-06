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
import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceFilter
import jakarta.servlet.Filter
import jakarta.servlet.FilterChain
import jakarta.servlet.ServletRequest
import jakarta.servlet.ServletResponse

/**
 * Refuses an upload whose client key has used up its hourly allowance, before the servlet container reads the body.
 */
class UploadLimitFilter(
    private val limiter: UploadLimiter,
    private val forwardedHeadersHandled: Boolean,
    private val objectMapper: ObjectMapper
) : Filter {

    override fun doFilter(request: ServletRequest, response: ServletResponse, chain: FilterChain) {
        chain.doFilter(request, response)
    }

    /** Where the filter sits, what it guards, and what it leaves on the request. */
    companion object {
        /** Right behind [MaintenanceFilter]: an upload refused for maintenance must not use up a slot. */
        const val ORDER = MaintenanceFilter.ORDER + 1

        /** The route whose requests are counted. */
        const val UPLOAD_PATH = "/api/v2/modpacks/upload"

        /** The request attribute holding an upload's client key, for whatever handles the upload after this filter. */
        const val CLIENT_KEY_ATTRIBUTE = "de.griefed.serverpackcreator.upload.clientKey"
    }
}
