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

import org.springframework.boot.cloud.CloudPlatform
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.web.server.autoconfigure.ForwardedHeaderStrategy
import org.springframework.core.env.Environment

/**
 * Whether the servlet container resolves a client's address from forwarded headers, decided as Spring Boot decides it:
 * the configured strategy, or the deprecated property it replaced, and otherwise whether the cloud platform Boot
 * detects is known to sit behind a proxy.
 */
object ForwardedHeaderHandling {

    /** Spring Boot's forwarded-header strategy property. */
    const val STRATEGY_KEY = "server.request.header.forwarded.strategy"

    /** The property [STRATEGY_KEY] replaced, which Spring Boot still reads. */
    const val DEPRECATED_STRATEGY_KEY = "server.forward-headers-strategy"

    /** Whether forwarded headers decide the remote address in [environment]. */
    fun isOn(environment: Environment): Boolean {
        val binder = Binder.get(environment)
        val strategy = binder.bind(STRATEGY_KEY, ForwardedHeaderStrategy::class.java).orElse(null)
        if (strategy != null) {
            return strategy != ForwardedHeaderStrategy.NONE
        }
        // native, framework or none; bound as text, because its enum is deprecated along with the property.
        val deprecated = binder.bind(DEPRECATED_STRATEGY_KEY, String::class.java).orElse(null)
        if (deprecated != null) {
            return !deprecated.trim().equals("none", ignoreCase = true)
        }
        return CloudPlatform.getActive(environment)?.isUsingForwardHeaders == true
    }
}
