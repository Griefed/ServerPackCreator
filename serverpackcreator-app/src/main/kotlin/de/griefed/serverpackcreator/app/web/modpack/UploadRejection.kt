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

/**
 * Why an upload or a generation request, or for [CROSS_SITE] any write, was refused, carried in [ZipResponse.rejection]
 * so a client can react to the reason rather than only show the message.
 */
enum class UploadRejection {
    /**
     * The client's address used up its hourly allowance of uploads, or on the generate route of generation requests;
     * [ZipResponse.retryAfterSeconds] says when the next is admitted.
     */
    HOURLY_LIMIT,

    /** The client's address is banned after an earlier threat; [ZipResponse.bannedUntil] says until when. */
    BANNED,

    /** The client's address is on the blacklist, which refuses every API request from it for good. */
    BLACKLISTED,

    /** The virus scan found a threat and the upload was discarded; [ZipResponse.bannedUntil] is set when that banned the address. */
    THREAT,

    /** The virus scan could not check the upload in full (too large, too deep or encrypted), so it was refused. */
    NOT_SCANNABLE,

    /** The virus scanner gave no answer, so the upload was refused unscanned. */
    SCANNER_UNAVAILABLE,

    /**
     * The uploads already waiting to be checked leave no room for this one, by the quarantine's byte budget or its
     * free-space floor; [ZipResponse.retryAfterSeconds] says when to try again.
     */
    QUARANTINE_FULL,

    /** A browser sent the write from a page on another website, which is refused whatever the address may do. */
    CROSS_SITE,

    /** The generation queue holds as many builds as it may; [ZipResponse.retryAfterSeconds] says when to try again. */
    QUEUE_FULL
}
