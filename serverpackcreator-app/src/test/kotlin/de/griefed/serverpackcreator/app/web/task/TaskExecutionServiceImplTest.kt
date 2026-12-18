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
import de.griefed.serverpackcreator.app.web.serverpack.ServerPack
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackService
import de.griefed.serverpackcreator.app.web.serverpack.customizing.RunConfiguration
import de.griefed.serverpackcreator.app.web.storage.SavedFile
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.time.Duration
import java.util.Collections
import java.util.Optional
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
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
        every { modpackService.recordProgress(any(), any()) } returns true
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
            modpackService, serverPackService, configurationHandler, serverPackHandler, eventService,
            GenerationQueueCapacity(50)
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
        every { modpackService.recordProgress(any(), any()) } returns true

        val failureWasReported = CountDownLatch(1)
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        every {
            eventService.submit("poisonedPack", any(), ModPackStatus.ERROR, any(), any())
        } answers { failureWasReported.countDown() }

        val queue = TaskExecutionServiceImpl(
            modpackService, serverPackService, configurationHandler, serverPackHandler, eventService,
            GenerationQueueCapacity(50)
        )
        queue.submitTaskInQueue(TaskDetail(poisoned).apply { runConfiguration = mockk(relaxed = true) })

        Assertions.assertTrue(
            failureWasReported.await(10, TimeUnit.SECONDS),
            "A task that threw left no ERROR event, so nothing downstream can tell it failed."
        )
    }

    /**
     * A generated server pack reaches its modpack as part of the progress the queue writes field by field, and no
     * earlier step's progress carries one.
     */
    @Test
    fun aGeneratedServerPackIsAddedToItsModpackWithTheGenerationsProgress() {
        val pack = ModPack().apply {
            assignEntityId(this, "generatedPack")
            fileID = "generatedPack"
            status = ModPackStatus.CHECKED
        }
        val built = tempDir.resolve("generatedPack_server_pack").createDirectories()
        val zip = tempDir.resolve("generatedPack_server_pack.zip").apply { writeText("zip") }
        val extracted = tempDir.resolve("generatedPack").createDirectories()
        every { serverPackHandler.run(any()) } returns
                ServerPackGeneration(built.toFile(), emptyList(), Optional.of(zip.toFile()), PackConfig(), emptyList())
        every { serverPackService.storeServerPackFile(any()) } returns SavedFile("storedId", "sha", zip, zip.fileName.toString(), 3L)
        justRun { serverPackService.saveServerPack(any()) }
        val recorded = Collections.synchronizedList(mutableListOf<Pair<ModPackStatus, ServerPack?>>())
        every { modpackService.recordProgress(any(), any()) } answers {
            recorded += firstArg<ModPack>().status to secondArg<ServerPack?>()
            true
        }
        val synced = CountDownLatch(1)
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        every {
            eventService.submit("generatedPack", any(), ModPackStatus.GENERATED, "Syncing ServerPack to database.", any())
        } answers { synced.countDown() }

        queue().submitTaskInQueue(task(pack).apply { packConfig = PackConfig().apply { modpackDir = extracted.toString() } })

        Assertions.assertTrue(synced.await(10, TimeUnit.SECONDS), "the generation never finished")
        val generated = recorded.filter { it.first == ModPackStatus.GENERATED }
        Assertions.assertEquals(listOf("generatedPack_server_pack.zip"), generated.map { it.second?.fileName }, "recorded: $recorded")
        Assertions.assertTrue(recorded.filterNot { it.first == ModPackStatus.GENERATED }.all { it.second == null }, "recorded: $recorded")
    }

    // --- maintenance: pause, a bounded wait, cancellation, resume ---------------------------------------------------

    private fun queue(capacity: Int = 50) = TaskExecutionServiceImpl(
        modpackService, serverPackService, configurationHandler, serverPackHandler, eventService,
        GenerationQueueCapacity(capacity)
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
        every { modpackService.recordProgress(any(), any()) } returns true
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

    /**
     * A server pack whose modpack was deleted while it was generated, so that the write of the generation's progress finds
     * nothing, is deleted with its archive, since nothing would refer to it, and its build ends there.
     */
    @Test
    fun aServerPackWhoseModpackWasDeletedDuringItsGenerationIsDeletedToo() {
        val pack = ModPack().apply {
            assignEntityId(this, "deletedPack")
            fileID = "deletedPack"
            status = ModPackStatus.CHECKED
        }
        val built = tempDir.resolve("deletedPack_server_pack").createDirectories()
        val zip = tempDir.resolve("deletedPack_server_pack.zip").apply { writeText("zip") }
        val extracted = tempDir.resolve("deletedPack").createDirectories()
        every { serverPackHandler.run(any()) } returns
                ServerPackGeneration(built.toFile(), emptyList(), Optional.of(zip.toFile()), PackConfig(), emptyList())
        every { serverPackService.storeServerPackFile(any()) } returns SavedFile("storedId", "sha", zip, zip.fileName.toString(), 3L)
        every { serverPackService.saveServerPack(any()) } answers { assignEntityId(firstArg<ServerPack>(), "orphanPack") }
        every { modpackService.recordProgress(any(), any()) } answers { firstArg<ModPack>().status != ModPackStatus.GENERATED }
        val deleted = CountDownLatch(1)
        every { serverPackService.deleteServerPack("orphanPack") } answers { deleted.countDown() }
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        val queue = queue()

        queue.submitTaskInQueue(task(pack).apply { packConfig = PackConfig().apply { modpackDir = extracted.toString() } })

        Assertions.assertTrue(deleted.await(10, TimeUnit.SECONDS), "the server pack of a deleted modpack was kept")
        Assertions.assertTrue(queue.awaitIdle(Duration.ofSeconds(5)))
        verify(exactly = 1) { eventService.submit("deletedPack", any(), any(), "Submitted task to queue.", any()) }
    }

    @Test
    fun aRunningStepCannotQueueItsNextStepWhilePaused() {
        val inside = CountDownLatch(1)
        val release = CountDownLatch(1)
        val pack = queuedModPack("checkedPack")
        blockInsideAPassingCheck(pack, inside, release)
        val stepEnded = CountDownLatch(1)
        every { modpackService.recordProgress(any(), any()) } answers {
            if (firstArg<ModPack>().status == ModPackStatus.CHECKED) {
                stepEnded.countDown()
            }
            true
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
        every { modpackService.recordProgress(any(), any()) } returns true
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
        every { modpackService.recordProgress(any(), any()) } returns true
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        val queue = queue()
        queue.submitTaskInQueue(task(pack))
        Assertions.assertTrue(inside.await(5, TimeUnit.SECONDS))

        queue.pause()
        Assertions.assertTrue(queue.cancelRunning(), "a running task was not reported as cancelled")
        release.countDown()
        Assertions.assertTrue(queue.awaitIdle(Duration.ofSeconds(5)))

        verify(exactly = 0) { eventService.submit("cancelledPack", any(), ModPackStatus.CHECKED, any(), any()) }
        verify(exactly = 1) { modpackService.recordProgress(any(), any()) }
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
        every { modpackService.recordProgress(any(), any()) } returns true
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
        every { modpackService.recordProgress(any(), any()) } returns true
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

    // --- one build at a time: a modpack with the same run configuration is never queued twice ----------------------

    /** A newly requested build of [modpackId] with [runConfigurationId], each request loading its own copy of both. */
    private fun request(modpackId: String, runConfigurationId: String) = TaskDetail(queuedModPack(modpackId)).apply {
        runConfiguration = RunConfiguration().apply { assignEntityId(this, runConfigurationId) }
    }

    /** Occupy the worker with a task of its own, blocked before it writes anything, until [release]. */
    private fun occupyTheWorker(queue: TaskExecutionServiceImpl, release: CountDownLatch) {
        val inside = CountDownLatch(1)
        val blocker = queuedModPack("blockerPack")
        blockBeforeAnyWrite(blocker, inside, release)
        queue.submitTaskInQueue(task(blocker))
        Assertions.assertTrue(inside.await(5, TimeUnit.SECONDS), "the worker never took the blocking task")
    }

    @Test
    fun aBuildWaitingInTheQueueIsNotQueuedAgain() {
        every { modpackService.recordProgress(any(), any()) } returns true
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        val release = CountDownLatch(1)
        val queue = queue()
        occupyTheWorker(queue, release)

        Assertions.assertEquals(QueueAdmission.QUEUED, queue.admit(request("pack", "rc")))
        Assertions.assertEquals(QueueAdmission.ALREADY_QUEUED, queue.admit(request("pack", "rc")))

        Assertions.assertEquals(1, queue.getQueueSize(), "the same build waits twice")
        verify(exactly = 1) { eventService.submit("pack", any(), any(), "Submitted task to queue.", any()) }
        release.countDown()
    }

    @Test
    fun aBuildBeingGeneratedIsNotQueuedAgain() {
        val inside = CountDownLatch(1)
        val release = CountDownLatch(1)
        val first = request("pack", "rc")
        blockInsideAPassingCheck(first.modpack, inside, release)
        every { modpackService.recordProgress(any(), any()) } returns true
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        val queue = queue()

        Assertions.assertEquals(QueueAdmission.QUEUED, queue.admit(first))
        Assertions.assertTrue(inside.await(5, TimeUnit.SECONDS), "the build never started")

        Assertions.assertEquals(QueueAdmission.ALREADY_QUEUED, queue.admit(request("pack", "rc")))
        Assertions.assertEquals(0, queue.getQueueSize(), "the running build was queued a second time")
        release.countDown()
    }

    /** Only the same modpack with the same run configuration is the same build. */
    @Test
    fun anotherConfigurationOrAnotherModpackIsAnotherBuild() {
        every { modpackService.recordProgress(any(), any()) } returns true
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        val release = CountDownLatch(1)
        val queue = queue()
        occupyTheWorker(queue, release)

        Assertions.assertEquals(QueueAdmission.QUEUED, queue.admit(request("pack", "rc1")))
        Assertions.assertEquals(QueueAdmission.QUEUED, queue.admit(request("pack", "rc2")))
        Assertions.assertEquals(QueueAdmission.QUEUED, queue.admit(request("otherPack", "rc1")))

        Assertions.assertEquals(3, queue.getQueueSize())
        release.countDown()
    }

    /**
     * Once a build has run every step to its end, the same request is a new build. The steps fill in the task as they go,
     * which changes what it equals, so this also holds the queue to telling builds apart by identity.
     */
    @Test
    fun aBuildThatRanToItsEndMayBeRequestedAgain() {
        val extracted = tempDir.resolve("extracted").createDirectories()
        val archive = tempDir.resolve("pack.zip").toFile().apply { writeText("pack") }
        every { modpackService.getModPackArchive(any()) } returns Optional.of(archive)
        every { modpackService.getPackConfigForModpack(any(), any()) } answers {
            PackConfig().apply { modpackDir = extracted.toString() }
        }
        every { configurationHandler.checkConfiguration(any<PackConfig>(), any(), any()) } returns ConfigCheck()
        every { serverPackHandler.run(any()) } returns ServerPackGeneration(
            tempDir.resolve("built").toFile(), listOf("the generation failed"), Optional.empty(), PackConfig(), emptyList()
        )
        every { modpackService.recordProgress(any(), any()) } returns true
        val synced = CountDownLatch(1)
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        every { eventService.submit("pack", any(), ModPackStatus.ERROR, "Syncing ModPack to database.", any()) } answers {
            synced.countDown()
        }
        val queue = queue()

        Assertions.assertEquals(QueueAdmission.QUEUED, queue.admit(request("pack", "rc")))
        Assertions.assertTrue(synced.await(10, TimeUnit.SECONDS), "the build never reached its last step")
        Assertions.assertTrue(queue.awaitIdle(Duration.ofSeconds(5)), "the last step never ended")

        Assertions.assertEquals(QueueAdmission.QUEUED, queue.admit(request("pack", "rc")), "the ended build still counts")
    }

    /** However many identical requests arrive at once, one of them is queued. */
    @Test
    fun identicalRequestsArrivingTogetherQueueOneBuild() {
        every { modpackService.recordProgress(any(), any()) } returns true
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        val release = CountDownLatch(1)
        val queue = queue()
        occupyTheWorker(queue, release)
        val requests = 8
        val together = CyclicBarrier(requests)
        val callers = Executors.newFixedThreadPool(requests)

        val answers = try {
            (1..requests).map {
                callers.submit<QueueAdmission> {
                    together.await(5, TimeUnit.SECONDS)
                    queue.admit(request("pack", "rc"))
                }
            }.map { it.get(10, TimeUnit.SECONDS) }
        } finally {
            callers.shutdownNow()
        }

        Assertions.assertEquals(1, answers.count { it == QueueAdmission.QUEUED }, "answers: $answers")
        Assertions.assertEquals(requests - 1, answers.count { it == QueueAdmission.ALREADY_QUEUED }, "answers: $answers")
        Assertions.assertEquals(1, queue.getQueueSize())
        release.countDown()
    }

    /** A request arriving while maintenance holds the queue is not queued, and is told so rather than dropped silently. */
    @Test
    fun aRequestWhileTheQueueIsPausedIsAnsweredAsPaused() {
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        val queue = queue()
        queue.pause()

        Assertions.assertEquals(QueueAdmission.PAUSED, queue.admit(request("pack", "rc")))

        Assertions.assertEquals(0, queue.getQueueSize())
        verify(exactly = 0) { eventService.submit("pack", any(), any(), any(), any()) }
    }

    /** A build a pause dropped no longer counts once the queue resumes. */
    @Test
    fun aBuildDroppedByAPauseMayBeRequestedAgainOnceResumed() {
        every { modpackService.recordProgress(any(), any()) } returns true
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        val release = CountDownLatch(1)
        val queue = queue()
        occupyTheWorker(queue, release)
        Assertions.assertEquals(QueueAdmission.QUEUED, queue.admit(request("pack", "rc")))

        Assertions.assertEquals(1, queue.pause())
        queue.resume()

        Assertions.assertEquals(QueueAdmission.QUEUED, queue.admit(request("pack", "rc")), "the dropped build still counts")
        release.countDown()
    }

    /** A request that maintenance paused the queue under, while its event was written, is not queued and holds nothing. */
    @Test
    fun aRequestPausedWhileItsEventIsWrittenIsNotQueuedAndHoldsNothing() {
        every { modpackService.recordProgress(any(), any()) } returns true
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        val release = CountDownLatch(1)
        val queue = queue()
        occupyTheWorker(queue, release)
        val writing = CountDownLatch(1)
        val paused = CountDownLatch(1)
        every { eventService.submit("pack", any(), any(), "Submitted task to queue.", any()) } answers {
            writing.countDown()
            Assertions.assertTrue(paused.await(5, TimeUnit.SECONDS), "the queue was never paused")
        } andThen Unit
        val caller = Executors.newSingleThreadExecutor()

        try {
            val answer = caller.submit<QueueAdmission> { queue.admit(request("pack", "rc")) }
            Assertions.assertTrue(writing.await(5, TimeUnit.SECONDS), "the request never wrote its event")
            queue.pause()
            paused.countDown()
            Assertions.assertEquals(QueueAdmission.PAUSED, answer.get(5, TimeUnit.SECONDS))
        } finally {
            caller.shutdownNow()
        }
        queue.resume()

        Assertions.assertEquals(QueueAdmission.QUEUED, queue.admit(request("pack", "rc")), "the paused request held its place")
        release.countDown()
    }

    /** A request whose event cannot be written is not queued, and does not hold its build's place. */
    @Test
    fun aRequestWhoseEventCannotBeWrittenIsNotQueuedAndHoldsNothing() {
        every { modpackService.recordProgress(any(), any()) } returns true
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        val release = CountDownLatch(1)
        val queue = queue()
        occupyTheWorker(queue, release)
        every { eventService.submit("pack", any(), any(), "Submitted task to queue.", any()) } throws
                IllegalStateException("database unreachable") andThen Unit

        Assertions.assertThrows(IllegalStateException::class.java) { queue.admit(request("pack", "rc")) }
        Assertions.assertEquals(0, queue.getQueueSize())

        Assertions.assertEquals(QueueAdmission.QUEUED, queue.admit(request("pack", "rc")), "the failed request held its place")
        release.countDown()
    }

    // --- capacity: builds queued or running, uploads' included, against which only a new request is refused ---------

    @Test
    fun aFullQueueRefusesANewBuildUntilOneEnds() {
        every { modpackService.getModPackArchive(any()) } returns Optional.empty()
        every { modpackService.recordProgress(any(), any()) } returns true
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        val firstEnded = CountDownLatch(1)
        every { eventService.submit("first", any(), ModPackStatus.ERROR, any(), any()) } answers { firstEnded.countDown() }
        val release = CountDownLatch(1)
        val queue = queue(capacity = 2)
        occupyTheWorker(queue, release)

        Assertions.assertEquals(QueueAdmission.QUEUED, queue.admit(request("first", "rc")))
        Assertions.assertTrue(queue.isFull(), "the running build and the waiting one do not fill a queue of two")
        Assertions.assertEquals(QueueAdmission.FULL, queue.admit(request("second", "rc")))
        Assertions.assertEquals(1, queue.getQueueSize(), "the refused build was queued")
        verify(exactly = 0) { eventService.submit("second", any(), any(), any(), any()) }

        release.countDown()
        Assertions.assertTrue(firstEnded.await(5, TimeUnit.SECONDS), "the first build never ran")
        Assertions.assertTrue(queue.awaitIdle(Duration.ofSeconds(5)))
        Assertions.assertFalse(queue.isFull(), "the ended builds still fill the queue")
        Assertions.assertEquals(QueueAdmission.QUEUED, queue.admit(request("second", "rc")))
    }

    /**
     * A waiting build that was cancelled, as a running build's next step is when maintenance cancels it, is dropped when
     * the worker takes it, never run, and gives its place back. At a capacity of one, only that place can admit the next
     * request once the running build has ended.
     */
    @Test
    fun aCancelledBuildDroppedFromTheQueueGivesItsPlaceBack() {
        every { modpackService.getModPackArchive(any()) } returns Optional.empty()
        every { modpackService.recordProgress(any(), any()) } returns true
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        val release = CountDownLatch(1)
        val queue = queue(capacity = 1)
        occupyTheWorker(queue, release)
        val cancelled = request("cancelled", "rc")
        queue.submitTaskInQueue(cancelled)
        cancelled.cancelled = true

        release.countDown()
        val until = System.nanoTime() + Duration.ofSeconds(5).toNanos()
        while (queue.getQueueSize() > 0 || queue.isFull()) {
            Assertions.assertTrue(System.nanoTime() < until, "the dropped build still holds its place")
            Thread.sleep(20)
        }

        Assertions.assertEquals(QueueAdmission.QUEUED, queue.admit(request("next", "rc")))
        // By identity: ModPack's equality ignores the id, so every modpack of this test equals every other.
        verify(exactly = 0) { modpackService.getModPackArchive(match { modpack -> modpack === cancelled.modpack }) }
    }

    /** An upload's build is never refused for a full queue, and fills it like any other. */
    @Test
    fun anUploadsBuildIsQueuedWhateverTheQueueHoldsAndCountsTowardsIt() {
        every { modpackService.recordProgress(any(), any()) } returns true
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        val release = CountDownLatch(1)
        val queue = queue(capacity = 1)
        occupyTheWorker(queue, release)
        Assertions.assertTrue(queue.isFull())

        queue.submitTaskInQueue(request("uploaded", "rc"))

        Assertions.assertEquals(1, queue.getQueueSize(), "an upload's build was refused for a full queue")
        Assertions.assertEquals(QueueAdmission.FULL, queue.admit(request("requested", "rc")))
        release.countDown()
    }

    /** A request for a build already in flight is told so, full queue or not. */
    @Test
    fun aDuplicateIsNamedAsSuchWhenTheQueueIsFull() {
        every { modpackService.recordProgress(any(), any()) } returns true
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        val release = CountDownLatch(1)
        val queue = queue(capacity = 2)
        occupyTheWorker(queue, release)
        Assertions.assertEquals(QueueAdmission.QUEUED, queue.admit(request("pack", "rc")))

        Assertions.assertEquals(QueueAdmission.ALREADY_QUEUED, queue.admit(request("pack", "rc")))
        release.countDown()
    }

    // --- a build that was generated meanwhile ------------------------------------------------------------------------

    /**
     * A request whose build was generated after the controller read its modpack is answered as built, and holds no
     * place. The check runs once the place is reserved, so a build that leaves the queue between the read and the
     * reservation has already left its pack, and an identical request arriving during the check is a duplicate.
     */
    @Test
    fun aBuildGeneratedAfterTheRequestWasReadIsAnsweredAsBuiltOnceItsPlaceIsReserved() {
        every { modpackService.recordProgress(any(), any()) } returns true
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        val release = CountDownLatch(1)
        val queue = queue()
        occupyTheWorker(queue, release)
        var duringTheCheck: QueueAdmission? = null

        val answer = queue.admit(request("pack", "rc")) {
            duringTheCheck = queue.admit(request("pack", "rc"))
            true
        }

        Assertions.assertEquals(QueueAdmission.ALREADY_BUILT, answer)
        Assertions.assertEquals(QueueAdmission.ALREADY_QUEUED, duringTheCheck, "the check ran before the place was reserved")
        Assertions.assertEquals(0, queue.getQueueSize(), "a built build was queued")
        verify(exactly = 0) { eventService.submit("pack", any(), any(), "Submitted task to queue.", any()) }
        Assertions.assertEquals(QueueAdmission.QUEUED, queue.admit(request("pack", "rc")), "the built answer held its place")
        release.countDown()
    }

    /** A built check that fails, a database out of reach say, fails the admission and gives its place back. */
    @Test
    fun aFailingBuiltCheckGivesItsPlaceBack() {
        every { modpackService.recordProgress(any(), any()) } returns true
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        val release = CountDownLatch(1)
        val queue = queue(capacity = 2)
        occupyTheWorker(queue, release)

        Assertions.assertThrows(IllegalStateException::class.java) {
            queue.admit(request("pack", "rc")) { throw IllegalStateException("the database did not answer") }
        }

        Assertions.assertFalse(queue.isFull(), "the failed admission kept its place")
        Assertions.assertEquals(QueueAdmission.QUEUED, queue.admit(request("pack", "rc")), "the failed admission still holds its build")
        release.countDown()
    }

    /**
     * A generation whose task is cancelled at [stage], after its server pack is stored. Answers the queue, the statuses the
     * progress writes carried as they were made (a `ModPack` is one mutable object, so a matcher would read its later
     * status), and a latch released by the write that links the pack.
     */
    private fun generationCancelledWhile(stage: String): Triple<TaskExecutionServiceImpl, List<ModPackStatus?>, CountDownLatch> {
        val pack = ModPack().apply {
            assignEntityId(this, "cancelledPack")
            fileID = "cancelledPack"
            status = ModPackStatus.CHECKED
        }
        val built = tempDir.resolve("cancelledPack_server_pack").createDirectories()
        val zip = tempDir.resolve("cancelledPack_server_pack.zip").apply { writeText("zip") }
        val extracted = tempDir.resolve("cancelledPack").createDirectories()
        val task = task(pack).apply { packConfig = PackConfig().apply { modpackDir = extracted.toString() } }
        every { serverPackHandler.run(any()) } returns
                ServerPackGeneration(built.toFile(), emptyList(), Optional.of(zip.toFile()), PackConfig(), emptyList())
        every { serverPackService.storeServerPackFile(any()) } returns SavedFile("storedId", "sha", zip, zip.fileName.toString(), 3L)
        every { serverPackService.saveServerPack(any()) } answers {
            assignEntityId(firstArg<ServerPack>(), "storedPack")
            if (stage == "saving the pack") task.cancelled = true
        }
        val written = Collections.synchronizedList(mutableListOf<ModPackStatus?>())
        val linked = CountDownLatch(1)
        every { modpackService.recordProgress(any(), any()) } answers {
            val status = firstArg<ModPack>().status
            written += status
            if (status == ModPackStatus.GENERATED) {
                if (stage == "linking the pack") task.cancelled = true
                linked.countDown()
            }
            true
        }
        justRun { serverPackService.deleteServerPack(any<String>()) }
        justRun { eventService.submit(any(), any(), any(), any(), any()) }
        val queue = queue()
        queue.submitTaskInQueue(task)
        return Triple(queue, written, linked)
    }

    /**
     * A generation cancelled after it stored its server pack and before it linked it to the modpack leaves a pack nothing
     * names, so it deletes it, as a cancelled generation deletes what it built.
     */
    @Test
    fun aGenerationCancelledBeforeItLinksItsPackDeletesThePack() {
        val (queue, written, _) = generationCancelledWhile("saving the pack")

        verify(timeout = 10_000, exactly = 1) { serverPackService.deleteServerPack("storedPack") }
        Assertions.assertTrue(queue.awaitIdle(Duration.ofSeconds(5)))
        Assertions.assertFalse(ModPackStatus.GENERATED in written, "the cancelled generation linked its pack: $written")
    }

    /** A cancel arriving once the pack is linked leaves it alone: the modpack names it, so deleting it would dangle. */
    @Test
    fun aGenerationCancelledAfterItLinksItsPackKeepsThePack() {
        val (queue, written, linked) = generationCancelledWhile("linking the pack")

        Assertions.assertTrue(linked.await(10, TimeUnit.SECONDS), "the pack was never linked: $written")
        Assertions.assertTrue(queue.awaitIdle(Duration.ofSeconds(5)))
        verify(exactly = 0) { serverPackService.deleteServerPack(any<String>()) }
    }
}
