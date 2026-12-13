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

/** Where an upload stands: [SCANNING] until its scan and its storing have ended, then [STORED] or [REFUSED]. */
enum class UploadState {
    /** Waiting for the virus scan, or being scanned or stored. */
    SCANNING,

    /** Stored, with its server pack's generation queued. */
    STORED,

    /** Not stored; the answer says why. */
    REFUSED
}

/**
 * What the upload route answers at once and the status route reports afterwards: the upload's id, its state, and once
 * it has ended, the [answer] the upload came to, the same answer the upload route used to give itself.
 */
data class UploadProgress(
    /** The id the status route knows the upload by. */
    val uploadId: String,
    /** Where the upload stands. */
    val state: UploadState,
    /** What the upload came to; `null` while it is [UploadState.SCANNING]. */
    val answer: ZipResponse?
)
