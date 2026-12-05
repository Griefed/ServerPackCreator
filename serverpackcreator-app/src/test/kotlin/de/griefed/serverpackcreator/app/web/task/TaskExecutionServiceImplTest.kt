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
package de.griefed.serverpackcreator.app.web.task

import de.griefed.serverpackcreator.api.config.ConfigCheck
import de.griefed.serverpackcreator.api.config.ConfigurationHandler
import de.griefed.serverpackcreator.api.config.PackConfig
import de.griefed.serverpackcreator.api.serverpack.ServerPackGeneration
import de.griefed.serverpackcreator.api.serverpack.ServerPackHandler
import de.griefed.serverpackcreator.app.web.assignEntityId
import de.griefed.serverpackcreator.app.web.modpack.ModPack
import de.griefed.serverpackcreator.app.web.modpack.ModPackService
import de.griefed.serverpackcreator.app.web.modpack.ModPackStatus
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackService
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.time.Duration
import java.util.Optional
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.writeText

/**
 * Guards the one worker thread behind the generation queue.
 *
 * The queue is drained by a single `while (true)` loop, so anything that escapes it takes the whole
 * webservice's generation capability down until the process restarts — silently, with no event and no
 * status change. That is what these assert against.
 */
class TaskExecutionServiceImplTest {

    @TempDir
    lateinit var tempDir: Path

    private val modpackService: ModPackService = mockk()
    private val serverPackService: ServerPackService = mockk()
    private val configurationHandler: ConfigurationHandler = mockk()
    private val serverPackHandler: ServerPackHandler = mockk()
    private val eventService: EventService = mockk()

    /** A queued [ModPack] carrying [id]. */
    private fun queuedModPack(id: String): ModPack = ModPack().apply {
        assignEntityId(this, id)
        fileID = id
        status = ModPackStatus.QUEUED
    }

    @Test
    fun aTaskThatThrowsDoesNotStopTheQueueFromDrainingTheNextOne() {
        val poisoned = queuedModPack("poisonedPack")
        val following = queuedModPack("followingPack")

        // The poisoned task reproduces the real throw: checkModpack raises StorageException the moment
        // the archive a queued modpack names is not on disk.
        every { modpackService.getModPackArchive(poisoned) } returns Optional.empty()

        val archive = tempDir.resolve("followingPack.zip").toFile().apply { writeText("pack") }
        every { modpackService.getModPackArchive(following) } returns Optional.of(archive)
        every { modpackService.saveModpack(any()) } returnsArgument 0
        every { modpackService.getPackConfigForModpack(any(), any()) } returns PackConfig()
        // A failing check keeps the task from cascading into an actual generation.
        every { configurationHandler.checkConfiguration(any<PackConfig>(), any(), any()) } returns
                ConfigCheck().apply { modpackErrors.add("checks not passed") }

        val followingWasChecked = CountDownLatch(1)
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        every {
            eventService.submit("followingPack", any(), ModPackStatus.CHECKING, any(), any())
        } answers { followingWasChecked.countDown() }

        val queue = TaskExecutionServiceImpl(
            modpackService, serverPackService, configurationHandler, serverPackHandler, eventService
        )
        queue.submitTaskInQueue(TaskDetail(poisoned).apply { runConfiguration = mockk(relaxed = true) })
        queue.submitTaskInQueue(TaskDetail(following).apply { runConfiguration = mockk(relaxed = true) })

        Assertions.assertTrue(
            followingWasChecked.await(10, TimeUnit.SECONDS),
            "The task queued behind a throwing one was never processed — the worker thread died with it."
        )
    }

    @Test
    fun aTaskThatThrowsIsReportedAsAnErrorRatherThanVanishing() {
        val poisoned = queuedModPack("poisonedPack")
        every { modpackService.getModPackArchive(poisoned) } returns Optional.empty()
        every { modpackService.saveModpack(any()) } returnsArgument 0

        val failureWasReported = CountDownLatch(1)
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        every {
            eventService.submit("poisonedPack", any(), ModPackStatus.ERROR, any(), any())
        } answers { failureWasReported.countDown() }

        val queue = TaskExecutionServiceImpl(
            modpackService, serverPackService, configurationHandler, serverPackHandler, eventService
        )
        queue.submitTaskInQueue(TaskDetail(poisoned).apply { runConfiguration = mockk(relaxed = true) })

        Assertions.assertTrue(
            failureWasReported.await(10, TimeUnit.SECONDS),
            "A task that threw left no ERROR event, so nothing downstream can tell it failed."
        )
    }

    // --- maintenance: pause, a bounded wait, cancellation, resume ---------------------------------------------------

    private fun queue() = TaskExecutionServiceImpl(
        modpackService, serverPackService, configurationHandler, serverPackHandler, eventService
    )

    private fun task(modpack: ModPack) = TaskDetail(modpack).apply { runConfiguration = mockk(relaxed = true) }

    /** Make [modpack]'s first step block inside `getModPackArchive`, before it writes anything, until [release]. */
    private fun blockBeforeAnyWrite(modpack: ModPack, inside: CountDownLatch, release: CountDownLatch) {
        every { modpackService.getModPackArchive(modpack) } answers {
            inside.countDown()
            release.await(10, TimeUnit.SECONDS)
            Optional.empty()
        }
    }

    /** Make the check of [modpack] pass, blocking inside `checkConfiguration` until [release]. */
    private fun blockInsideAPassingCheck(modpack: ModPack, inside: CountDownLatch, release: CountDownLatch) {
        val archive = tempDir.resolve("${modpack.id}.zip").toFile().apply { writeText("pack") }
        every { modpackService.getModPackArchive(modpack) } returns Optional.of(archive)
        every { modpackService.getPackConfigForModpack(any(), any()) } returns PackConfig()
        every { configurationHandler.checkConfiguration(any<PackConfig>(), any(), any()) } answers {
            inside.countDown()
            release.await(10, TimeUnit.SECONDS)
            ConfigCheck()
        }
    }

    @Test
    fun pausingDropsTheWaitingTasksAndRefusesNewOnes() {
        val inside = CountDownLatch(1)
        val release = CountDownLatch(1)
        val running = queuedModPack("runningPack")
        blockBeforeAnyWrite(running, inside, release)
        every { modpackService.saveModpack(any()) } returnsArgument 0
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        val queue = queue()
        queue.submitTaskInQueue(task(running))
        Assertions.assertTrue(inside.await(5, TimeUnit.SECONDS))
        queue.submitTaskInQueue(task(queuedModPack("waitingPack")))
        queue.submitTaskInQueue(task(queuedModPack("alsoWaitingPack")))

        Assertions.assertEquals(2, queue.pause(), "the two waiting tasks were not dropped")
        Assertions.assertEquals(0, queue.getQueueSize())
        queue.submitTaskInQueue(task(queuedModPack("latePack")))

        Assertions.assertEquals(0, queue.getQueueSize(), "a task was admitted while the queue was paused")
        verify(exactly = 0) { eventService.submit("latePack", any(), any(), any(), any()) }
        release.countDown()
    }

    @Test
    fun aRunningStepCannotQueueItsNextStepWhilePaused() {
        val inside = CountDownLatch(1)
        val release = CountDownLatch(1)
        val pack = queuedModPack("checkedPack")
        blockInsideAPassingCheck(pack, inside, release)
        val stepEnded = CountDownLatch(1)
        every { modpackService.saveModpack(any()) } answers {
            if (firstArg<ModPack>().status == ModPackStatus.CHECKED) {
                stepEnded.countDown()
            }
            firstArg()
        }
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        val queue = queue()
        queue.submitTaskInQueue(task(pack))
        Assertions.assertTrue(inside.await(5, TimeUnit.SECONDS))

        queue.pause()
        release.countDown()
        Assertions.assertTrue(stepEnded.await(5, TimeUnit.SECONDS))
        // The next step is queued right after that save, on the same thread; give it the moment it would take.
        Thread.sleep(300)

        verify(exactly = 1) { eventService.submit("checkedPack", any(), any(), "Submitted task to queue.", any()) }
        Assertions.assertEquals(0, queue.getQueueSize(), "the next step was queued while the queue was paused")
    }

    @Test
    fun awaitingIdleWaitsForTheRunningStepWithinItsBound() {
        val inside = CountDownLatch(1)
        val release = CountDownLatch(1)
        val running = queuedModPack("runningPack")
        blockBeforeAnyWrite(running, inside, release)
        every { modpackService.saveModpack(any()) } returnsArgument 0
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        val queue = queue()
        queue.submitTaskInQueue(task(running))
        Assertions.assertTrue(inside.await(5, TimeUnit.SECONDS))

        Assertions.assertFalse(queue.awaitIdle(Duration.ofMillis(200)), "reported idle while a step was running")
        release.countDown()
        Assertions.assertTrue(queue.awaitIdle(Duration.ofSeconds(5)), "never became idle after the step ended")
    }

    @Test
    fun aCancelledCheckWritesNothingAfterTheCancellation() {
        val inside = CountDownLatch(1)
        val release = CountDownLatch(1)
        val pack = queuedModPack("cancelledPack")
        blockInsideAPassingCheck(pack, inside, release)
        every { modpackService.saveModpack(any()) } returnsArgument 0
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        val queue = queue()
        queue.submitTaskInQueue(task(pack))
        Assertions.assertTrue(inside.await(5, TimeUnit.SECONDS))

        queue.pause()
        Assertions.assertTrue(queue.cancelRunning(), "a running task was not reported as cancelled")
        release.countDown()
        Assertions.assertTrue(queue.awaitIdle(Duration.ofSeconds(5)))

        verify(exactly = 0) { eventService.submit("cancelledPack", any(), ModPackStatus.CHECKED, any(), any()) }
        verify(exactly = 1) { modpackService.saveModpack(any()) }
    }

    @Test
    fun aCancelledGenerationStoresNothingAndDeletesWhatItBuilt() {
        val inside = CountDownLatch(1)
        val release = CountDownLatch(1)
        val pack = ModPack().apply {
            assignEntityId(this, "generatingPack")
            fileID = "generatingPack"
            status = ModPackStatus.CHECKED
        }
        val built = tempDir.resolve("generatingPack_server_pack").createDirectories()
        built.resolve("mods").createDirectories().resolve("a.jar").writeText("jar")
        val zip = tempDir.resolve("generatingPack_server_pack.zip").apply { writeText("zip") }
        val extracted = tempDir.resolve("generatingPack").createDirectories()
        every { serverPackHandler.run(any()) } answers {
            inside.countDown()
            release.await(10, TimeUnit.SECONDS)
            ServerPackGeneration(built.toFile(), emptyList(), Optional.of(zip.toFile()), PackConfig(), emptyList())
        }
        every { modpackService.saveModpack(any()) } returnsArgument 0
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        val queue = queue()
        queue.submitTaskInQueue(task(pack).apply { packConfig = PackConfig().apply { modpackDir = extracted.toString() } })
        Assertions.assertTrue(inside.await(5, TimeUnit.SECONDS))

        queue.pause()
        Assertions.assertTrue(queue.cancelRunning())
        release.countDown()
        Assertions.assertTrue(queue.awaitIdle(Duration.ofSeconds(5)))

        verify(exactly = 0) { serverPackService.storeServerPackFile(any()) }
        verify(exactly = 0) { serverPackService.saveServerPack(any()) }
        Assertions.assertFalse(built.exists(), "the cancelled generation left its server pack behind")
        Assertions.assertFalse(zip.exists(), "the cancelled generation left its archive behind")
        Assertions.assertFalse(extracted.exists(), "the cancelled generation left its extracted modpack behind")
    }

    @Test
    fun resumingAdmitsTasksAgain() {
        val pack = queuedModPack("resumedPack")
        val checked = CountDownLatch(1)
        every { modpackService.getModPackArchive(pack) } returns Optional.empty()
        every { modpackService.saveModpack(any()) } returnsArgument 0
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        every { eventService.submit("resumedPack", any(), ModPackStatus.ERROR, any(), any()) } answers { checked.countDown() }
        val queue = queue()

        queue.pause()
        queue.resume()
        queue.submitTaskInQueue(task(pack))

        Assertions.assertTrue(checked.await(5, TimeUnit.SECONDS), "a task submitted after resume was never run")
    }

    @Test
    fun cancellingWhileIdleReportsNothingToCancel() {
        Assertions.assertFalse(queue().cancelRunning())
    }
}
