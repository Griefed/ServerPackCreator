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

import de.griefed.serverpackcreator.app.web.modpack.ZipResponse
import de.griefed.serverpackcreator.app.web.upload.ClientKey
import de.griefed.serverpackcreator.app.web.upload.UploadBans
import org.apache.logging.log4j.kotlin.cachedLoggerOf
import org.springframework.http.ResponseEntity
import org.springframework.core.io.InputStreamSource

/**
 * Decides, from a scan, whether an upload may be stored: a clean upload may, a threat is discarded and bans its
 * address unless the whitelist names it, an upload clamd could not scan in full is refused without a ban, and so is one
 * whose verdict was cut off or came in no known shape. While clamd gives no answer the upload is refused, or with
 * [failOpen] stored unscanned.
 */
class UploadScreening(
    private val scanner: FileScanner,
    private val bans: UploadBans,
    private val failOpen: Boolean
) {

    /**
     * `null` when [upload], sent from [remoteAddress], may be stored; otherwise the answer refusing it. The signature
     * a threat matched is logged with the uploader's client key and never put in the answer.
     */
    fun screen(upload: InputStreamSource, remoteAddress: String): ResponseEntity<ZipResponse>? {
        val clientKey = ClientKey.of(remoteAddress)
        val outcome = scanner.scan(upload)
        if (outcome !is ScanOutcome.Unavailable) {
            scanner.checkCapacity()
        }
        return when (outcome) {
            ScanOutcome.Clean -> null
            is ScanOutcome.Threat -> {
                val bannedUntil = bans.ban(remoteAddress)
                val ban = when {
                    bannedUntil != null -> " Uploads from it are barred until $bannedUntil."
                    bans.whitelisted(remoteAddress) -> " It is on the whitelist, so it was not banned."
                    else -> ""
                }
                log.warn("Discarded an upload from $clientKey: ClamAV found ${outcome.signature}.$ban")
                ScanRefusal.threat(bannedUntil)
            }
            is ScanOutcome.NotScannable -> {
                log.warn("ClamAV could not scan an upload from $clientKey in full (${outcome.reason}). It was refused.")
                ScanRefusal.notScannable()
            }
            is ScanOutcome.IncompleteVerdict -> {
                log.warn(
                    "ClamAV's verdict on an upload from $clientKey was cut off (${outcome.reason}). It was refused, " +
                            "whatever the fail-open setting, because the verdict may have named a threat."
                )
                ScanRefusal.unavailable()
            }
            is ScanOutcome.UnrecognisedVerdict -> {
                log.warn(
                    "ClamAV's verdict on an upload from $clientKey could not be read (${outcome.reason}). It was refused, " +
                            "whatever the fail-open setting, because the verdict may have named a threat."
                )
                ScanRefusal.unavailable()
            }
            is ScanOutcome.Unavailable -> if (failOpen) {
                log.warn(
                    "ClamAV gave no answer (${outcome.reason}). The upload from $clientKey is stored unscanned, " +
                            "as the scan's fail-open setting allows."
                )
                null
            } else {
                log.warn("ClamAV gave no answer (${outcome.reason}). The upload from $clientKey was refused.")
                ScanRefusal.unavailable()
            }
        }
    }

    /** The screening's logger, where every refusal and every unscanned upload is reported. */
    companion object {
        private val log by lazy { cachedLoggerOf(UploadScreening::class.java) }
    }
}
