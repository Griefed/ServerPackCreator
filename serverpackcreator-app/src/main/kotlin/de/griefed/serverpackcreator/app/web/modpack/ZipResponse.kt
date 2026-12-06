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
package de.griefed.serverpackcreator.app.web.modpack

import com.fasterxml.jackson.annotation.JsonInclude

/**
 * What an upload is answered with: whether it was accepted, why, and the ids of whatever it produced or matched. The
 * last three fields appear only on a refusal that carries them, so every other answer keeps its shape.
 */
class ZipResponse(
    /** What to tell the user, whether or not the upload was accepted. */
    val message: String,
    /** Whether the upload was accepted. `false` still carries a [message] explaining why. */
    val success: Boolean,
    /** The created modpack's id, or `null` when nothing was created. */
    val modPackId: String?,
    /** The run configuration's id, or `null` when the upload carried none. */
    val runConfigId: String?,
    /** An already-generated server pack's id, when the upload turned out to be a duplicate. */
    val serverPackId: String?,
    /** The queue status the modpack starts in, or `null` when nothing was queued. */
    val status: ModPackStatus?,
    /** Why the upload was refused before it was read, or `null` when it was not. */
    @get:JsonInclude(JsonInclude.Include.NON_NULL)
    val rejection: UploadRejection? = null,
    /** Seconds until a refused upload may be retried, for a refusal that says so. */
    @get:JsonInclude(JsonInclude.Include.NON_NULL)
    val retryAfterSeconds: Long? = null,
    /** When the uploading address's ban ends, as an ISO-8601 instant, for a refusal that comes with one. */
    @get:JsonInclude(JsonInclude.Include.NON_NULL)
    val bannedUntil: String? = null
) {
    /** Compares every field; this is a response body, so two responses are equal exactly when they say the same thing. */
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as ZipResponse

        if (message != other.message) return false
        if (success != other.success) return false
        if (modPackId != other.modPackId) return false
        if (runConfigId != other.runConfigId) return false
        if (serverPackId != other.serverPackId) return false
        if (status != other.status) return false
        if (rejection != other.rejection) return false
        if (retryAfterSeconds != other.retryAfterSeconds) return false
        if (bannedUntil != other.bannedUntil) return false

        return true
    }

    /** Hashes the same fields [equals] compares. */
    override fun hashCode(): Int {
        var result = message.hashCode()
        result = 31 * result + success.hashCode()
        result = 31 * result + modPackId.hashCode()
        result = 31 * result + runConfigId.hashCode()
        result = 31 * result + serverPackId.hashCode()
        result = 31 * result + status.hashCode()
        result = 31 * result + rejection.hashCode()
        result = 31 * result + retryAfterSeconds.hashCode()
        result = 31 * result + bannedUntil.hashCode()
        return result
    }

    /** Every field, for a log line. */
    override fun toString(): String {
        return "ZipResponse(message='$message', success=$success, modPackId=$modPackId, configId=$runConfigId, serverPackId=$serverPackId, status=$status, rejection=$rejection, retryAfterSeconds=$retryAfterSeconds, bannedUntil=$bannedUntil)"
    }
}