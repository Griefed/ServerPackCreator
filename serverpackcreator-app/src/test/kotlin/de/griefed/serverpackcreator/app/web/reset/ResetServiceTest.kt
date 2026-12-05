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
package de.griefed.serverpackcreator.app.web.reset

import de.griefed.serverpackcreator.api.ApiProperties
import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceGate
import de.griefed.serverpackcreator.app.web.modpack.ModPack
import de.griefed.serverpackcreator.app.web.task.TaskDetail
import de.griefed.serverpackcreator.app.web.task.TaskExecutionService
import io.mockk.every
import io.mockk.mockk
import org.apache.logging.log4j.Level
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.core.LogEvent
import org.apache.logging.log4j.core.Logger
import org.apache.logging.log4j.core.appender.AbstractAppender
import org.apache.logging.log4j.core.config.Property
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.writeText

/**
 * [ResetService] with a fake queue and a fake database over a real home directory: what it deletes, what it keeps, the
 * order it does things in, and that a failed database step leaves every file where it was.
 */
class ResetServiceTest {

    @TempDir
    lateinit var tempDir: Path

    private val gate = MaintenanceGate()
    private val queue = RecordingQueue()
    private val store = RecordingStore()
    private val clock = Clock.fixed(Instant.parse("2027-03-28T00:00:00Z"), ZoneOffset.UTC)
    private val apiProperties: ApiProperties = mockk()

    private lateinit var home: Path
    private lateinit var modpacks: Path
    private lateinit var serverPacks: Path

    /** Records what the reset asked of the generation queue, in order. */
    private class RecordingQueue(var idle: Boolean = true) : TaskExecutionService {
        val calls = mutableListOf<String>()
        var pauseFailure: RuntimeException? = null

        override fun pause(): Int {
            calls += "pause"
            pauseFailure?.let { throw it }
            return 2
        }

        override fun awaitIdle(timeout: Duration): Boolean {
            calls += "awaitIdle($timeout)"
            return idle
        }

        override fun cancelRunning(): Boolean {
            calls += "cancelRunning"
            return true
        }

        override fun resume() {
            calls += "resume"
        }

        override fun submitTaskInQueue(taskDetail: TaskDetail) = error("a reset never submits")
        override fun getQueueSize(): Int = 0
        override fun clearQueue(): String = error("a reset pauses the queue rather than clearing it")
        override fun removeTaskForModpack(modpack: ModPack): String = error("not used by a reset")
        override fun getQueueDetails(): List<TaskDetail> = emptyList()
    }

    /** Records what the reset asked the database to delete, and can fail on demand. */
    private class RecordingStore : ResetStore {
        val wiped = mutableListOf<List<Class<*>>>()
        var failure: RuntimeException? = null
        var duringWipe: () -> Unit = {}

        override fun wipe(documents: List<Class<*>>): DatabaseWipe {
            duringWipe()
            wiped += documents
            failure?.let { throw it }
            return DatabaseWipe(documents.associate { it.simpleName to 1L }, 3)
        }
    }

    /** The reset's own log lines, level and text, captured per test. */
    private val logged = mutableListOf<Pair<Level, String>>()
    private val resetLogger = LogManager.getLogger(ResetService::class.java) as Logger
    private val appender = object : AbstractAppender("resetServiceTest", null, null, true, Property.EMPTY_ARRAY) {
        override fun append(event: LogEvent) {
            synchronized(logged) { logged += event.level to event.message.formattedMessage }
        }
    }

    @AfterEach
    fun detach() {
        resetLogger.removeAppender(appender)
        appender.stop()
    }

    @BeforeEach
    fun layout() {
        appender.start()
        resetLogger.addAppender(appender)
        home = tempDir.resolve("home").createDirectories()
        modpacks = home.resolve("modpacks").createDirectories()
        serverPacks = home.resolve("server-packs").createDirectories()
        modpacks.resolve("0123456789abcdef01234567.zip").writeText("archive")
        modpacks.resolve("0123456789abcdef01234567/mods").createDirectories().resolve("a.jar").writeText("jar")
        serverPacks.resolve("89abcdef0123456789abcdef.zip").writeText("server pack")
        home.resolve("manifests").createDirectories().resolve("minecraft-manifest.json").writeText("{}")
        home.resolve("serverpackcreator.properties").writeText("keep=me")
        every { apiProperties.homeDirectory } answers { home.toFile() }
        every { apiProperties.modpacksDirectory } answers { modpacks.toFile() }
        every { apiProperties.serverPacksDirectory } answers { serverPacks.toFile() }
    }

    private fun service() = ResetService(
        gate, queue, store, apiProperties, clock, StorageWipe(tempDir.resolve("user-home").createDirectories())
    )

    @Test
    fun theDatabaseIsAskedToDeleteExactlyTheAllowList() {
        service().reset()

        assertEquals(listOf(ResetCollections.WIPE), store.wiped)
        assertEquals(emptySet<Class<*>>(), store.wiped.flatten().intersect(ResetCollections.KEEP.toSet()))
    }

    @Test
    fun bothStorageDirectoriesAreEmptiedAndTheRestOfTheHomeIsKept() {
        val outcome = service().reset()

        assertNotNull(outcome)
        assertTrue(outcome!!.complete, "$outcome")
        assertEquals(emptyList<Path>(), modpacks.listDirectoryEntries())
        assertEquals(emptyList<Path>(), serverPacks.listDirectoryEntries())
        assertTrue(home.resolve("manifests/minecraft-manifest.json").exists(), "the reset took the manifests")
        assertTrue(home.resolve("serverpackcreator.properties").exists(), "the reset took the settings")
        assertEquals(listOf(2, 1), outcome.directories.map { it.removed })
    }

    @Test
    fun aStorageDirectoryOutsideTheHomeIsRefusedAndTheResetSaysItIsIncomplete() {
        serverPacks = tempDir.resolve("server-packs-elsewhere").createDirectories()
        serverPacks.resolve("pack.zip").writeText("pack")

        val outcome = service().reset()!!

        assertFalse(outcome.complete)
        assertTrue(serverPacks.resolve("pack.zip").exists())
        assertNotNull(outcome.directories.single { it.directory == serverPacks }.refusal)
        assertEquals(emptyList<Path>(), modpacks.listDirectoryEntries(), "one refused directory stopped the other")
    }

    @Test
    fun aFailedDatabaseStepLeavesEveryFileInPlace() {
        store.failure = IllegalStateException("the database went away")

        val outcome = service().reset()!!

        assertFalse(outcome.complete)
        assertTrue(outcome.databaseFailure.orEmpty().contains("the database went away"), "${outcome.databaseFailure}")
        assertNull(outcome.database)
        assertEquals(emptyList<DirectoryWipe>(), outcome.directories)
        assertTrue(modpacks.resolve("0123456789abcdef01234567.zip").exists())
        assertTrue(serverPacks.resolve("89abcdef0123456789abcdef.zip").exists())
        assertEquals("resume", queue.calls.last(), "a failed reset left the generation queue paused")
    }

    @Test
    fun aResetRunAgainAfterAFailedDatabaseStepCompletes() {
        store.failure = IllegalStateException("the database went away")
        service().reset()
        store.failure = null

        val outcome = service().reset()!!

        assertTrue(outcome.complete, "$outcome")
        assertEquals(emptyList<Path>(), modpacks.listDirectoryEntries())
        assertEquals(emptyList<Path>(), serverPacks.listDirectoryEntries())
    }

    @Test
    fun theQueueIsPausedThenWaitedForThenResumed() {
        val outcome = service().reset()!!

        assertEquals(listOf("pause", "awaitIdle(${ResetService.RUNNING_TASK_TIMEOUT})", "resume"), queue.calls)
        assertEquals(2, outcome.tasksDropped)
        assertFalse(outcome.runningTaskCancelled)
    }

    @Test
    fun aGenerationStillRunningAtTheBoundIsCancelled() {
        queue.idle = false

        val outcome = service().reset()!!

        assertEquals(
            listOf("pause", "awaitIdle(${ResetService.RUNNING_TASK_TIMEOUT})", "cancelRunning", "resume"),
            queue.calls
        )
        assertTrue(outcome.runningTaskCancelled)
    }

    @Test
    fun theGateIsClosedWhileTheDatabaseIsWiped() {
        var closedDuringWipe = false
        store.duringWipe = { closedDuringWipe = gate.isClosed }

        service().reset()

        assertTrue(closedDuringWipe, "uploads could land while the database was being wiped")
        assertFalse(gate.isClosed, "the gate stayed closed after the reset")
    }

    @Test
    fun aResetWhileAnotherMaintenanceHoldsTheGateDoesNothing() {
        val outcome = gate.closeFor(Duration.ofSeconds(1)) { java.util.Optional.ofNullable(service().reset()) }

        assertEquals(java.util.Optional.empty<ResetOutcome>(), outcome)
        assertEquals(emptyList<List<Class<*>>>(), store.wiped)
        assertTrue(modpacks.resolve("0123456789abcdef01234567.zip").exists())
    }

    @Test
    fun theOutcomeIsStampedByTheClock() {
        val outcome = service().reset()!!

        assertEquals(clock.instant(), outcome.startedAt)
        assertEquals(clock.instant(), outcome.finishedAt)
    }

    /**
     * A step after the database's that throws still ends in an outcome and a report: the directory it failed on says
     * why, the other directory is still emptied, and the queue and the gate are given back.
     */
    @Test
    fun aFileStepThatThrowsIsReportedAndTheOtherDirectoryIsStillEmptied() {
        val real = StorageWipe(tempDir.resolve("user-home").createDirectories())
        val storageWipe = mockk<StorageWipe>()
        every { storageWipe.wipe(modpacks, any()) } throws SecurityException("access to the modpacks denied")
        every { storageWipe.wipe(serverPacks, any()) } answers { real.wipe(firstArg(), secondArg()) }

        val outcome = ResetService(gate, queue, store, apiProperties, clock, storageWipe).reset()

        assertNotNull(outcome, "the failure escaped the reset")
        assertFalse(outcome!!.complete)
        assertNotNull(outcome.database, "the database step's result was lost")
        val failed = outcome.directories.single { it.directory == modpacks }
        assertTrue(failed.failures.any { it.contains("access to the modpacks denied") }, "$failed")
        assertEquals(emptyList<Path>(), serverPacks.listDirectoryEntries(), "one failed directory stopped the other")
        assertEquals("resume", queue.calls.last())
        assertFalse(gate.isClosed)
        assertTrue(logged.any { (level, text) -> level == Level.ERROR && text.startsWith("Reset INCOMPLETE") }, "$logged")
    }

    /**
     * A queue that cannot be paused does not stop the reset: it wipes as far as it can, says what failed, and resumes
     * the queue.
     */
    @Test
    fun aQueueThatCannotBePausedIsReportedAndTheResetStillWipes() {
        queue.pauseFailure = IllegalStateException("the queue's lock is gone")

        val outcome = service().reset()

        assertNotNull(outcome, "the failure escaped the reset")
        assertFalse(outcome!!.complete)
        assertTrue(outcome.failures.any { it.contains("the queue's lock is gone") }, "${outcome.failures}")
        assertEquals(listOf(ResetCollections.WIPE), store.wiped)
        assertEquals(emptyList<Path>(), modpacks.listDirectoryEntries())
        assertEquals("resume", queue.calls.last())
        assertTrue(logged.any { (level, text) -> level == Level.ERROR && text.startsWith("Reset INCOMPLETE") }, "$logged")
    }

    /**
     * A request still inside the gate when the drain runs out does not stop the reset, which wipes everything and
     * says in its summary that it went ahead without that request, because what the request stores afterwards stays.
     */
    @Test
    fun aGateThatDoesNotDrainStillResetsAndItsSummarySaysSo() {
        val inside = CountDownLatch(1)
        val release = CountDownLatch(1)
        val request = Thread { gate.runUnlessClosed { inside.countDown(); release.await(); true } }
        request.start()
        assertTrue(inside.await(5, TimeUnit.SECONDS))
        try {
            val outcome = ResetService(
                gate, queue, store, apiProperties, clock,
                StorageWipe(tempDir.resolve("user-home").createDirectories()), Duration.ofMillis(100)
            ).reset()

            assertNotNull(outcome)
            assertFalse(outcome!!.drained)
            assertEquals(listOf(ResetCollections.WIPE), store.wiped)
            assertEquals(emptyList<Path>(), modpacks.listDirectoryEntries())
            assertEquals(emptyList<Path>(), serverPacks.listDirectoryEntries())
            val summary = logged.last()
            assertEquals(Level.WARN, summary.first, "$logged")
            assertTrue(summary.second.contains("still running"), summary.second)
        } finally {
            release.countDown()
            request.join(5_000)
        }
    }
}
