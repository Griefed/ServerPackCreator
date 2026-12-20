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

import de.griefed.serverpackcreator.api.settings.WebserviceConfig
import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceGate
import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceRefusal
import de.griefed.serverpackcreator.app.web.modpack.ModPackStatus
import de.griefed.serverpackcreator.app.web.modpack.UploadForm
import de.griefed.serverpackcreator.app.web.modpack.UploadProgress
import de.griefed.serverpackcreator.app.web.modpack.UploadRejection
import de.griefed.serverpackcreator.app.web.modpack.UploadState
import de.griefed.serverpackcreator.app.web.modpack.ZipResponse
import de.griefed.serverpackcreator.app.web.upload.UploadBans
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.mock.env.MockEnvironment
import org.springframework.mock.web.MockMultipartFile
import org.springframework.web.multipart.MultipartFile
import java.io.File
import java.net.URI
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pins the upload's way through the intake: accepted at once with an id, scanned in the background, then stored or
 * refused with a `ZipResponse` as its answer, every waiting file deleted whatever the outcome, and what an upload came
 * to kept for an hour after it ended. An executor that runs each task inline makes the background deterministic; one
 * that keeps the task makes the waiting visible.
 */
internal class UploadIntakeTest {
    @TempDir
    lateinit var quarantine: File

    private var now: Instant = Instant.parse("2026-12-13T12:00:00Z")
    private val clock = object : Clock() {
        override fun instant(): Instant = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
    }
    private val bans = UploadBans(true, InMemoryBanStore(), clock)
    private val form = UploadForm("1.20.1", "Forge", "47.2.0", "-Xmx4G", "oculus-", "")
    private val address = "203.0.113.7"
    private val part = MockMultipartFile("file", "pack.zip", "application/zip", "zipzipzip".toByteArray())
    private val inline = Executor { task -> task.run() }

    /** Every file the commit was handed, each checked to exist at that moment. */
    private val committed = mutableListOf<File>()
    private val storing: (File, UploadForm) -> ResponseEntity<ZipResponse> = { landed, _ ->
        assertTrue(landed.isFile, "The waiting file must exist while it is stored")
        committed += landed
        ResponseEntity.ok(ZipResponse("Stored.", true, "mp1", "rc1", null, ModPackStatus.QUEUED))
    }

    private fun land(upload: MultipartFile): File? =
        File(quarantine, "1-orig-${upload.originalFilename}").apply { writeBytes(upload.bytes) }

    private fun intake(
        outcome: ScanOutcome,
        commit: (File, UploadForm) -> ResponseEntity<ZipResponse> = storing,
        executor: Executor = inline,
        failOpen: Boolean = false,
        land: (MultipartFile) -> File? = ::land
    ) = UploadIntake(land, UploadScreening({ outcome }, bans, failOpen), commit, executor, clock)

    private fun accepted(answer: ResponseEntity<*>): UploadProgress {
        assertEquals(HttpStatus.ACCEPTED, answer.statusCode, "Answer: ${answer.body}")
        return answer.body as UploadProgress
    }

    private fun assertQuarantineEmpty() =
        assertEquals(emptyList<String>(), quarantine.list()?.toList(), "Nothing may be left waiting in the quarantine")

    @Test
    fun aCleanUploadIsAcceptedAtOnceAndStoredInTheBackground() {
        val intake = intake(ScanOutcome.Clean)

        val answer = intake.accept(part, form, address)

        val accepted = accepted(answer)
        assertEquals(UploadState.SCANNING, accepted.state)
        assertNull(accepted.answer)
        assertEquals(URI.create("/api/v2/modpacks/upload/${accepted.uploadId}"), answer.headers.location)
        val ended = intake.progress(accepted.uploadId)
        assertEquals(UploadState.STORED, ended?.state)
        assertEquals("mp1", ended?.answer?.modPackId)
        assertEquals("rc1", ended?.answer?.runConfigId)
        assertEquals(1, committed.size)
        assertQuarantineEmpty()
    }

    @Test
    fun whileItWaitsForItsScanTheUploadIsScanning() {
        val waiting = mutableListOf<Runnable>()
        val intake = intake(ScanOutcome.Clean, executor = Executor { task -> waiting += task })

        val uploadId = accepted(intake.accept(part, form, address)).uploadId

        assertEquals(UploadState.SCANNING, intake.progress(uploadId)?.state)
        assertEquals(1, quarantine.list()?.size, "The upload waits in the quarantine")
        waiting.single().run()
        assertEquals(UploadState.STORED, intake.progress(uploadId)?.state)
        assertQuarantineEmpty()
    }

    @Test
    fun aThreatIsRefusedBansItsAddressAndIsNeverStored() {
        val intake = intake(ScanOutcome.Threat("Win.Test.EICAR_HDB-1"))

        val ended = intake.progress(accepted(intake.accept(part, form, address)).uploadId)

        assertEquals(UploadState.REFUSED, ended?.state)
        assertEquals(UploadRejection.THREAT, ended?.answer?.rejection)
        assertNotNull(ended?.answer?.bannedUntil, "The answer names the ban's end")
        assertNotNull(bans.bannedUntil(address))
        assertTrue(committed.isEmpty())
        assertQuarantineEmpty()
    }

    @Test
    fun anUploadTheScannerCannotCheckInFullIsRefusedWithoutABan() {
        val intake = intake(ScanOutcome.NotScannable("Heuristics.Limits.Exceeded.MaxFileSize"))

        val ended = intake.progress(accepted(intake.accept(part, form, address)).uploadId)

        assertEquals(UploadState.REFUSED, ended?.state)
        assertEquals(UploadRejection.NOT_SCANNABLE, ended?.answer?.rejection)
        assertNull(bans.bannedUntil(address))
        assertTrue(committed.isEmpty())
        assertQuarantineEmpty()
    }

    @Test
    fun whileClamdGivesNoAnswerTheUploadIsRefusedUnlessTheScanFailsOpen() {
        val closed = intake(ScanOutcome.Unavailable("Connection refused"))
        val refused = closed.progress(accepted(closed.accept(part, form, address)).uploadId)
        assertEquals(UploadState.REFUSED, refused?.state)
        assertEquals(UploadRejection.SCANNER_UNAVAILABLE, refused?.answer?.rejection)
        assertTrue(committed.isEmpty())

        val open = intake(ScanOutcome.Unavailable("Connection refused"), failOpen = true)
        val stored = open.progress(accepted(open.accept(part, form, address)).uploadId)
        assertEquals(UploadState.STORED, stored?.state)
        assertEquals(1, committed.size)
        assertQuarantineEmpty()
    }

    /** A duplicate, or an archive that fails validation, is refused by the storing, naming the modpack it matched. */
    @Test
    fun aRefusalFromTheStoringIsTheUploadsAnswer() {
        val duplicate: (File, UploadForm) -> ResponseEntity<ZipResponse> = { _, _ ->
            ResponseEntity.badRequest()
                .body(ZipResponse("Modpack already exists.", false, "mp0", "rc1", null, ModPackStatus.ERROR))
        }
        val intake = intake(ScanOutcome.Clean, commit = duplicate)

        val ended = intake.progress(accepted(intake.accept(part, form, address)).uploadId)

        assertEquals(UploadState.REFUSED, ended?.state)
        assertEquals("mp0", ended?.answer?.modPackId)
        assertEquals("Modpack already exists.", ended?.answer?.message)
        assertQuarantineEmpty()
    }

    @Test
    fun anUploadArrivingWithEveryScanTakenOrQueuedIsRefusedAtOnce() {
        val intake = intake(ScanOutcome.Clean, executor = Executor { throw RejectedExecutionException("full") })

        val answer = intake.accept(part, form, address)

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, answer.statusCode)
        assertNotNull(answer.headers.getFirst(HttpHeaders.RETRY_AFTER))
        assertEquals(UploadRejection.SCANNER_UNAVAILABLE, (answer.body as ZipResponse).rejection)
        assertQuarantineEmpty()
    }

    @Test
    fun aFailureWhileScanningOrStoringStillEndsTheUpload() {
        val broken: (File, UploadForm) -> ResponseEntity<ZipResponse> =
            { _, _ -> throw IllegalStateException("broken") }
        val intake = intake(ScanOutcome.Clean, commit = broken)

        val ended = intake.progress(accepted(intake.accept(part, form, address)).uploadId)

        assertEquals(UploadState.REFUSED, ended?.state)
        assertFalse(ended?.answer?.success ?: true)
        assertQuarantineEmpty()
    }

    /**
     * A scan takes minutes, so it never holds the maintenance gate: a reset can close the gate while one runs. Only the
     * storing enters it.
     */
    @Test
    fun theScanRunsOutsideTheMaintenanceGate() {
        val gate = MaintenanceGate()
        var closedDuringTheScan: Boolean? = null
        val scanner = FileScanner {
            closedDuringTheScan = gate.closeFor(Duration.ofSeconds(1)) { everyoneLeft -> everyoneLeft }
            ScanOutcome.Clean
        }
        val gated: (File, UploadForm) -> ResponseEntity<ZipResponse> = { landed, form ->
            gate.runUnlessClosed { storing(landed, form) } ?: MaintenanceRefusal.entity()
        }
        val intake = UploadIntake(::land, UploadScreening(scanner, bans, false), gated, inline, clock)

        val ended = intake.progress(accepted(intake.accept(part, form, address)).uploadId)

        assertEquals(true, closedDuringTheScan, "The gate could not be closed while the scan ran")
        assertEquals(UploadState.STORED, ended?.state, "The gate opens again once maintenance ends")
    }

    /** A part the server cannot put on its own disk, a full one say, is the server's failure, not the client's. */
    @Test
    fun aPartThatCannotBePutOnDiskIsRefusedWithoutAScan() {
        val intake = intake(ScanOutcome.Clean, land = { null })

        val answer = intake.accept(part, form, address)

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, answer.statusCode)
        assertFalse((answer.body as ZipResponse).success)
        assertTrue(committed.isEmpty())
    }

    @Test
    fun anEndedUploadIsForgottenAnHourAfterItEnded() {
        val intake = intake(ScanOutcome.Clean)
        val first = accepted(intake.accept(part, form, address)).uploadId

        now = now.plus(UploadIntake.KEPT).plus(Duration.ofSeconds(1))
        val second = accepted(intake.accept(part, form, address)).uploadId

        assertNull(intake.progress(first), "An upload that ended over an hour ago is forgotten")
        assertNotNull(intake.progress(second))
    }

    @Test
    fun anUploadThisInstanceNeverTookHasNoProgress() {
        assertNull(intake(ScanOutcome.Clean).progress("0b5c3a1e-0000-4000-8000-000000000000"))
    }

    @Test
    fun preparingTheQuarantineEmptiesWhatAStoppedApplicationLeftBehind() {
        File(quarantine, "1-orig-left.zip").writeText("left")
        File(quarantine, "extracted").apply { mkdirs() }.resolve("inside").writeText("left")
        val missing = File(quarantine, "not-yet")

        UploadQuarantine.prepare(quarantine.toPath())
        UploadQuarantine.prepare(missing.toPath())

        assertEquals(emptyList<String>(), quarantine.list()?.filter { it != missing.name })
        assertTrue(missing.isDirectory, "A missing quarantine is created")
    }

    /**
     * An `Error` while scanning or storing ends the upload too, as a failure, before it reaches the worker: otherwise
     * the status stays SCANNING, the page polls it forever, and it is never forgotten.
     */
    @Test
    fun anErrorWhileScanningOrStoringStillEndsTheUpload() {
        val waiting = mutableListOf<Runnable>()
        val broken: (File, UploadForm) -> ResponseEntity<ZipResponse> = { _, _ -> throw NoClassDefFoundError("simulated") }
        val intake = intake(ScanOutcome.Clean, commit = broken, executor = Executor { task -> waiting += task })
        val uploadId = accepted(intake.accept(part, form, address)).uploadId

        assertThrows(NoClassDefFoundError::class.java) { waiting.single().run() }

        val ended = intake.progress(uploadId)
        assertEquals(UploadState.REFUSED, ended?.state, "Progress after an Error: $ended")
        assertFalse(ended?.answer?.success ?: true)
        assertQuarantineEmpty()
        now = now.plus(UploadIntake.KEPT).plus(Duration.ofSeconds(1))
        intake.accept(part, form, address)
        assertNull(intake.progress(uploadId), "An upload ended by an Error is forgotten an hour later like any other")
    }

    /**
     * With its worker busy and every waiting place taken, the executor the application builds refuses the next upload:
     * the refused file is deleted and never stored, and every upload that got a place is stored once the worker is
     * free.
     */
    @Test
    fun theRealExecutorRefusesAnUploadBeyondItsPlacesAndKeepsNothingOfIt() {
        val executor = UploadIntakeConfiguration().uploadScanExecutor(
            MockEnvironment().withProperty(WebserviceConfig.SCAN_CONCURRENCY_KEY, "1")
        )
        val release = CountDownLatch(1)
        val scanner = FileScanner {
            release.await()
            ScanOutcome.Clean
        }
        val landings = AtomicInteger()
        val unique: (MultipartFile) -> File? = { upload ->
            File(quarantine, "${landings.incrementAndGet()}-orig-${upload.originalFilename}").apply { writeBytes(upload.bytes) }
        }
        val intake = UploadIntake(unique, UploadScreening(scanner, bans, false), storing, executor, clock)
        try {
            val places = 1 + UploadIntakeConfiguration.WAITING_PER_WORKER
            val placed = (1..places).map { accepted(intake.accept(part, form, address)).uploadId }

            val refused = intake.accept(part, form, address)

            assertEquals(HttpStatus.SERVICE_UNAVAILABLE, refused.statusCode)
            assertEquals(places, quarantine.list()?.size, "The refused upload's file was kept")
            release.countDown()
            executor.shutdown()
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS))
            assertEquals(List(places) { UploadState.STORED }, placed.map { intake.progress(it)?.state })
            assertEquals(places, committed.size, "The refused upload was stored")
            assertQuarantineEmpty()
        } finally {
            release.countDown()
            executor.shutdownNow()
        }
    }

    /** An upload the quarantine has no room for is refused with 503 before it lands, and nothing waits. */
    @Test
    fun anUploadTheQuarantineHasNoRoomForIsRefusedBeforeItLands() {
        var landed = 0
        var asked = -1L
        val intake = UploadIntake(
            { upload -> landed++; land(upload) },
            UploadScreening({ ScanOutcome.Clean }, bans, false),
            storing,
            inline,
            clock,
            { size -> asked = size; false }
        )

        val answer = intake.accept(part, form, address)

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, answer.statusCode)
        assertEquals(0, landed)
        assertEquals(part.size, asked)
        assertTrue(committed.isEmpty())
        assertQuarantineEmpty()
        assertEquals(UploadRejection.SCANNER_UNAVAILABLE, (answer.body as ZipResponse).rejection)
    }
}
