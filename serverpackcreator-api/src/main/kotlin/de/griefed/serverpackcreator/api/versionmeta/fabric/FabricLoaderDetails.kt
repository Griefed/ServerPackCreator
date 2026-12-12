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
package de.griefed.serverpackcreator.api.versionmeta.fabric

import com.fasterxml.jackson.databind.ObjectMapper
import de.griefed.serverpackcreator.api.utilities.common.WebUtilities
import de.griefed.serverpackcreator.api.versionmeta.VersionMetaConfig
import java.io.IOException
import java.net.URI
import java.util.*

/**
 * The Fabric meta service's server profile for one Minecraft and Fabric version combination, read through
 * [WebUtilities.openTimedStream] so a stalled service cannot hang the caller. [urlPrefix] is the service's address.
 *
 * @author Griefed
 */
internal class FabricLoaderDetails(
    private val objectMapper: ObjectMapper,
    private val webUtilities: WebUtilities,
    private val urlPrefix: String = VersionMetaConfig.FABRIC_LOADER_DETAILS_URL_PREFIX
) {
    private val json = VersionMetaConfig.FABRIC_LOADER_DETAILS_JSON_SUFFIX

    /**
     * The details for [minecraftVersion] and [modloaderVersion], or empty when the service does not know the
     * combination or gives no answer in time.
     *
     * @author Griefed
     */
    fun getDetails(
        minecraftVersion: String,
        modloaderVersion: String
    ): Optional<FabricDetails> = try {
        webUtilities.openTimedStream(URI("$urlPrefix$minecraftVersion/$modloaderVersion$json").toURL()).use { stream ->
            Optional.of(objectMapper.readValue(stream, FabricDetails::class.java))
        }
    } catch (_: IOException) {
        // The service refuses an unknown combination with 400, and a timeout or an unreachable host lands here too.
        Optional.empty()
    }
}
