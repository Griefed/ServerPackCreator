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
package de.griefed.serverpackcreator.app.web.scan

import de.griefed.serverpackcreator.app.web.modpack.ModPackStatus
import de.griefed.serverpackcreator.app.web.modpack.UploadRejection
import de.griefed.serverpackcreator.app.web.modpack.ZipResponse
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import java.time.Instant

/** The answers [UploadScreening] refuses an upload with, one per outcome that is not clean. */
object ScanRefusal {

    /** How long a client waits before retrying an upload clamd could not be asked about. */
    const val UNAVAILABLE_RETRY_AFTER_SECONDS = 60L

    /** A threat, discarded; [bannedUntil] is when the address's ban ends, or `null` when it was not banned. */
    fun threat(bannedUntil: Instant?): ResponseEntity<ZipResponse> {
        val ban = if (bannedUntil == null) "" else " Requests from this address are refused until $bannedUntil."
        return answer(
            HttpStatus.UNPROCESSABLE_CONTENT,
            refusal(
                "The upload was discarded on security grounds.$ban", UploadRejection.THREAT,
                bannedUntil = bannedUntil?.toString()
            )
        )
    }

    /** An upload clamd could not scan in full, refused without a ban. */
    fun notScannable(): ResponseEntity<ZipResponse> = answer(
        HttpStatus.UNPROCESSABLE_CONTENT,
        refusal(
            "The virus scanner could not check this archive in full, because it is too large, too deeply nested or " +
                    "encrypted, so it was not accepted.",
            UploadRejection.NOT_SCANNABLE
        )
    )

    /** An upload refused because clamd gave no answer. */
    fun unavailable(): ResponseEntity<ZipResponse> = ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
        .header(HttpHeaders.RETRY_AFTER, UNAVAILABLE_RETRY_AFTER_SECONDS.toString())
        .contentType(MediaType.APPLICATION_JSON)
        .body(
            refusal(
                "The virus scanner is not available right now, so the upload was not accepted. " +
                        "Try again in a few minutes.",
                UploadRejection.SCANNER_UNAVAILABLE,
                retryAfterSeconds = UNAVAILABLE_RETRY_AFTER_SECONDS
            )
        )

    /** An upload refused because the uploads already waiting for their scan leave no room for it. */
    fun quarantineFull(): ResponseEntity<ZipResponse> = ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
        .header(HttpHeaders.RETRY_AFTER, UNAVAILABLE_RETRY_AFTER_SECONDS.toString())
        .contentType(MediaType.APPLICATION_JSON)
        .body(
            refusal(
                "The server has no room right now for another upload waiting for its virus scan, so the upload was " +
                        "not accepted. Try again in a few minutes.",
                UploadRejection.SCANNER_UNAVAILABLE,
                retryAfterSeconds = UNAVAILABLE_RETRY_AFTER_SECONDS
            )
        )

    private fun answer(status: HttpStatus, body: ZipResponse): ResponseEntity<ZipResponse> =
        ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(body)

    private fun refusal(
        message: String,
        rejection: UploadRejection,
        retryAfterSeconds: Long? = null,
        bannedUntil: String? = null
    ) = ZipResponse(
        message = message,
        success = false,
        modPackId = null,
        runConfigId = null,
        serverPackId = null,
        status = ModPackStatus.ERROR,
        rejection = rejection,
        retryAfterSeconds = retryAfterSeconds,
        bannedUntil = bannedUntil
    )
}
