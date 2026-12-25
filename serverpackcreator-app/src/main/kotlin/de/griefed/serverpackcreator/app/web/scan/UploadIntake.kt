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

import de.griefed.serverpackcreator.api.utilities.common.deleteQuietly
import de.griefed.serverpackcreator.app.web.modpack.ModPackStatus
import de.griefed.serverpackcreator.app.web.modpack.UploadForm
import de.griefed.serverpackcreator.app.web.modpack.UploadProgress
import de.griefed.serverpackcreator.app.web.modpack.UploadState
import de.griefed.serverpackcreator.app.web.modpack.ZipResponse
import de.griefed.serverpackcreator.app.web.upload.ClientKey
import org.apache.logging.log4j.kotlin.cachedLoggerOf
import org.springframework.core.io.FileSystemResource
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.multipart.MultipartFile
import java.io.File
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException

/**
 * Takes an upload into quarantine and answers at once, then scans it in the background and stores or refuses it,
 * keeping what it came to for the status route. No scan holds an upload's request open, so a proxy in front of
 * ServerPackCreator waits only for the upload itself.
 *
 * [land] puts the request's part into the quarantine, and each file there belongs to the one task that deletes it when
 * it ends. [commit] stores an upload the scan let through. What an upload came to is kept in memory for [KEPT] after it
 * ended, which suits one instance, as the upload limit does.
 */
class UploadIntake(
    private val land: (MultipartFile) -> File?,
    private val screening: UploadScreening,
    private val commit: (File, UploadForm) -> ResponseEntity<ZipResponse>,
    private val executor: Executor,
    private val clock: Clock,
    /** Whether an upload of the given size may wait in the quarantine; everything may unless a room is given. */
    private val room: (Long) -> Boolean = { true }
) {
    private val uploads = ConcurrentHashMap<String, Tracked>()

    /** An upload's progress, and when it ended; `null` while it has not. */
    private class Tracked(val progress: UploadProgress, val endedAt: Instant?)

    /**
     * Quarantines [file], sent from [remoteAddress] with [form], and queues its scan: 202 with the upload's id and a
     * `Location` to follow its status at. 503 with nothing kept when every scan and every place in the queue is taken,
     * or when the quarantine has no room for it, and 500 when the part cannot be put on disk.
     */
    fun accept(file: MultipartFile, form: UploadForm, remoteAddress: String): ResponseEntity<*> {
        forgetEndedBefore(clock.instant().minus(KEPT))
        if (!room(file.size)) {
            log.warn("The quarantine has no room for an upload of ${file.size} bytes from ${ClientKey.of(remoteAddress)}.")
            return ScanRefusal.quarantineFull()
        }
        val waiting = land(file) ?: return notLanded()
        val uploadId = UUID.randomUUID().toString()
        val scanning = UploadProgress(uploadId, UploadState.SCANNING, null)
        uploads[uploadId] = Tracked(scanning, null)
        try {
            executor.execute { process(uploadId, waiting, form, remoteAddress) }
        } catch (_: RejectedExecutionException) {
            uploads.remove(uploadId)
            waiting.deleteQuietly()
            log.warn("Every scan is taken or queued, so the upload from ${ClientKey.of(remoteAddress)} was refused.")
            return ScanRefusal.unavailable()
        }
        return ResponseEntity.accepted().location(URI.create("$STATUS_PATH/$uploadId")).body(scanning)
    }

    /** Where the upload with [uploadId] stands; `null` when this instance never took it, or forgot it after [KEPT]. */
    fun progress(uploadId: String): UploadProgress? = uploads[uploadId]?.progress

    /**
     * Scans and stores, or refuses, the upload waiting in [waiting], and records what it came to. Whatever goes wrong,
     * the upload ends, as a failure: a status left at SCANNING keeps its page waiting and is never forgotten. An
     * `Error` is rethrown once the upload has ended.
     */
    private fun process(uploadId: String, waiting: File, form: UploadForm, remoteAddress: String) {
        var answer: ResponseEntity<ZipResponse>? = null
        try {
            answer = screening.screen(FileSystemResource(waiting), remoteAddress) ?: commit(waiting, form)
        } catch (failure: Exception) {
            log.error("Scanning or storing the upload from ${ClientKey.of(remoteAddress)} failed.", failure)
        } catch (failure: Error) {
            log.error("Scanning or storing the upload from ${ClientKey.of(remoteAddress)} failed.", failure)
            throw failure
        } finally {
            waiting.deleteQuietly()
            end(uploadId, answer ?: failed())
        }
    }

    private fun end(uploadId: String, answer: ResponseEntity<ZipResponse>) {
        val state = if (answer.body?.success == true) UploadState.STORED else UploadState.REFUSED
        uploads[uploadId] = Tracked(UploadProgress(uploadId, state, answer.body), clock.instant())
    }

    private fun forgetEndedBefore(cutoff: Instant) {
        uploads.values.removeIf { tracked -> tracked.endedAt?.isBefore(cutoff) == true }
    }

    /** The server could not write the part to its own disk, a full one say, which is no fault of the client's. */
    private fun notLanded(): ResponseEntity<ZipResponse> = ResponseEntity.internalServerError()
        .contentType(MediaType.APPLICATION_JSON)
        .body(ended("The modpack you uploaded could not be stored. Please try again later."))

    private fun failed(): ResponseEntity<ZipResponse> = ResponseEntity.internalServerError()
        .contentType(MediaType.APPLICATION_JSON)
        .body(ended("The upload could not be scanned or stored. Please try again."))

    private fun ended(message: String) = ZipResponse(
        message = message,
        success = false,
        modPackId = null,
        runConfigId = null,
        serverPackId = null,
        status = ModPackStatus.ERROR
    )

    /** How long an ended upload stays known, and the route its status is read from. */
    companion object {
        /** How long what an upload came to stays available after it ended. */
        val KEPT: Duration = Duration.ofHours(1)

        /** The route an upload's status is read from, followed by its id. */
        const val STATUS_PATH = "/api/v2/modpacks/upload"

        private val log by lazy { cachedLoggerOf(UploadIntake::class.java) }
    }
}

/** The directory an upload waits in for its scan, outside the modpacks root the file cleanup sweeps. */
object UploadQuarantine {

    /**
     * Creates [directory] if it is missing and empties it: whatever is left in it belongs to a scan an application
     * stopped before finishing, and no task is left to delete it.
     */
    fun prepare(directory: Path): Path {
        Files.createDirectories(directory)
        directory.toFile().listFiles()?.forEach { leftover -> leftover.deleteRecursively() }
        return directory
    }
}
