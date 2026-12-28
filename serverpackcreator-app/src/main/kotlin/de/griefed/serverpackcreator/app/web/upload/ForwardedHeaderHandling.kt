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

import org.apache.logging.log4j.kotlin.cachedLoggerOf
import org.springframework.boot.cloud.CloudPlatform
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.web.server.autoconfigure.ForwardedHeaderStrategy
import org.springframework.core.env.Environment

/**
 * Whether the servlet container resolves a client's address from forwarded headers, decided as Spring Boot decides it:
 * the configured strategy, or the deprecated property it replaced, and otherwise whether the cloud platform Boot
 * detects is known to sit behind a proxy. The `framework` strategy is refused, see [refuseFramework].
 */
object ForwardedHeaderHandling {
    private val log by lazy { cachedLoggerOf(ForwardedHeaderHandling::class.java) }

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

    /**
     * Refuses to go on when [environment] has Spring's own filter resolve forwarded headers, under either property.
     * `ForwardedHeaderFilter` takes the client's address from the leftmost `Forwarded` or `X-Forwarded-For` value and
     * asks no proxy whether it set it, so any client could choose its address, and with it its upload limit, its ban and
     * its place on the address lists, behind a proxy that replaces `X-Forwarded-For` too.
     *
     * @throws IllegalStateException naming the property and the strategy to use instead.
     */
    fun refuseFramework(environment: Environment) {
        val key = frameworkKey(environment) ?: return
        val reason = "$key=framework lets every client choose the address ServerPackCreator sees, through a Forwarded " +
                "or X-Forwarded-For header it sends itself, which defeats the upload limit, the bans and the IP lists, " +
                "so the webservice does not start with it. Behind a reverse proxy that replaces X-Forwarded-For, set " +
                "$STRATEGY_KEY=web-server, which believes that header only from an internal proxy; without a proxy, " +
                "remove $key."
        log.error(reason)
        throw IllegalStateException(reason)
    }

    /** The property that selects the `framework` strategy in [environment], `null` when none does. */
    private fun frameworkKey(environment: Environment): String? {
        val binder = Binder.get(environment)
        val strategy = binder.bind(STRATEGY_KEY, ForwardedHeaderStrategy::class.java).orElse(null)
        if (strategy != null) {
            return STRATEGY_KEY.takeIf { strategy == ForwardedHeaderStrategy.FRAMEWORK }
        }
        val deprecated = binder.bind(DEPRECATED_STRATEGY_KEY, String::class.java).orElse(null)
        return DEPRECATED_STRATEGY_KEY.takeIf { deprecated?.trim()?.equals("framework", ignoreCase = true) == true }
    }
}
