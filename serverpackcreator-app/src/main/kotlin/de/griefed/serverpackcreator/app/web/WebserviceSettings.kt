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
package de.griefed.serverpackcreator.app.web

import de.griefed.serverpackcreator.api.PropertyStore
import de.griefed.serverpackcreator.api.settings.WebserviceConfig
import org.springframework.core.env.Environment

/**
 * A [WebserviceConfig] over the values Spring resolved for [keys] from every configuration source, so a setting the
 * webservice reads means exactly what its accessor in `-api` says.
 */
internal fun webserviceConfigOf(environment: Environment, vararg keys: String): WebserviceConfig {
    val store = PropertyStore()
    for (key in keys) {
        environment.getProperty(key)?.let { value -> store.define(key, value) }
    }
    return WebserviceConfig(store)
}
