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

import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.CrossOrigin
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/** The read-only side of the upload limit: how many more uploads the asking address may make, and whether it is banned. */
@RestController
@CrossOrigin(origins = ["*"])
@RequestMapping("/api/v2/modpacks/upload")
class UploadAllowanceController(private val limiter: UploadLimiter, private val bans: UploadBans) {

    /** The asking address's allowance and ban, under the same key an upload from it would count against. */
    @GetMapping("/allowance", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun allowance(request: HttpServletRequest): UploadAllowance {
        val clientKey = ClientKey.of(request.remoteAddr)
        val bannedUntil = bans.bannedUntil(clientKey)
        return limiter.allowance(clientKey).copy(banned = bannedUntil != null, bannedUntil = bannedUntil?.toString())
    }
}
