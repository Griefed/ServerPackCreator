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
package de.griefed.serverpackcreator.app.web.scheduling

import de.griefed.serverpackcreator.api.ApiProperties
import de.griefed.serverpackcreator.app.web.assignEntityId
import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceGate
import de.griefed.serverpackcreator.app.web.modpack.ModPack
import de.griefed.serverpackcreator.app.web.modpack.ModPackRepository
import de.griefed.serverpackcreator.app.web.modpack.ModPackService
import de.griefed.serverpackcreator.app.web.modpack.ModPackStatus
import de.griefed.serverpackcreator.app.web.serverpack.ServerPack
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackRepository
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
import kotlin.io.path.createDirectories

/**
 * Characterization of [DatabaseCleanupSchedule]: it removes rows whose file is gone, and every row
 * left in `ERROR`. The opposite direction from [FileCleanupSchedule], and the only deletion mechanism
 * the webservice documents.
 *
 * `cleanDatabase` is private — Spring invokes it reflectively through `@Scheduled`, and so does this.
 */
class DatabaseCleanupScheduleTest {

    @TempDir
    lateinit var tempDir: Path

    private val modpackRepository: ModPackRepository = mockk()
    private val modpackService: ModPackService = mockk()
    private val serverPackRepository: ServerPackRepository = mockk()

    private val maintenanceGate = MaintenanceGate()

    private lateinit var modpackRoot: Path

    /** Builds the schedule over fresh directories, with the repositories answering [modpacks]/[serverPacks]. */
    private fun schedule(modpacks: List<ModPack>, serverPacks: List<ServerPack> = emptyList()): DatabaseCleanupSchedule {
        modpackRoot = tempDir.resolve("modpacks").also { it.createDirectories() }
        val apiProperties: ApiProperties = mockk()
        every { apiProperties.modpacksDirectory } returns modpackRoot.toFile()
        every { apiProperties.serverPacksDirectory } returns
                tempDir.resolve("server-packs").also { it.createDirectories() }.toFile()
        every { modpackRepository.findAll() } returns modpacks
        every { serverPackRepository.findAll() } returns serverPacks
        justRun { modpackService.deleteModpack(any()) }
        return DatabaseCleanupSchedule(modpackRepository, modpackService, serverPackRepository, maintenanceGate, apiProperties)
    }

    /** Runs the private, `@Scheduled` sweep. */
    private fun sweep(schedule: DatabaseCleanupSchedule) {
        DatabaseCleanupSchedule::class.java.getDeclaredMethod("cleanDatabase")
            .apply { isAccessible = true }
            .invoke(schedule)
    }

    /** A persisted-looking [ModPack] with [id], [fileID] and [status]. */
    private fun modPack(id: String, fileID: String, status: ModPackStatus = ModPackStatus.GENERATED): ModPack =
        ModPack().apply {
            assignEntityId(this, id)
            this.fileID = fileID
            this.status = status
        }

    @Test
    fun theSweepSkipsWhileMaintenanceRuns() {
        val schedule = schedule(listOf(modPack("packId", "fileId", ModPackStatus.ERROR)))

        maintenanceGate.closeFor(Duration.ofSeconds(1)) {
            sweep(schedule)
            true
        }

        verify(exactly = 0) { modpackRepository.findAll() }
        verify(exactly = 0) { modpackService.deleteModpack(any()) }
    }

    @Test
    fun aModpackWhoseArchiveIsStillOnDiskIsKept() {
        val schedule = schedule(listOf(modPack("packId", "fileId")))
        modpackRoot.resolve("fileId.zip").toFile().writeText("still here")

        sweep(schedule)

        verify(exactly = 0) { modpackService.deleteModpack(any()) }
    }

    @Test
    fun aModpackWhoseArchiveIsGoneIsDeleted() {
        val schedule = schedule(listOf(modPack("packId", "fileId")))

        sweep(schedule)

        verify(exactly = 1) { modpackService.deleteModpack("packId") }
    }

    @Test
    fun everyModpackLeftInErrorIsDeletedEvenWhenItsArchiveIsStillThere() {
        val schedule = schedule(listOf(modPack("packId", "fileId", ModPackStatus.ERROR)))
        modpackRoot.resolve("fileId.zip").toFile().writeText("still here")

        sweep(schedule)

        verify(exactly = 1) { modpackService.deleteModpack("packId") }
    }

    /**
     * A modpack left in ERROR by a failed regeneration still holds the server packs earlier builds made, so the sweep
     * keeps it. Anyone may request a regeneration, and a failing one would otherwise get the upload deleted overnight.
     */
    @Test
    fun aModpackInErrorThatHoldsAServerPackIsKept() {
        val generated = ServerPack(0, null, "packFile", "pack", null, "packId").apply { assignEntityId(this, "generated") }
        val schedule = schedule(listOf(modPack("packId", "fileId", ModPackStatus.ERROR).apply { serverPacks.add(generated) }))
        modpackRoot.resolve("fileId.zip").toFile().writeText("still here")

        sweep(schedule)

        verify(exactly = 0) { modpackService.deleteModpack(any()) }
    }

    /** Holding a server pack does not keep a modpack whose own archive is gone. */
    @Test
    fun aModpackWhoseArchiveIsGoneIsDeletedEvenWhenItHoldsAServerPack() {
        val generated = ServerPack(0, null, "packFile", "pack", null, "packId").apply { assignEntityId(this, "generated") }
        val schedule = schedule(listOf(modPack("packId", "fileId", ModPackStatus.ERROR).apply { serverPacks.add(generated) }))

        sweep(schedule)

        verify(exactly = 1) { modpackService.deleteModpack("packId") }
    }

    @Test
    fun aModpackStillGeneratingIsKeptWhileItsArchiveExists() {
        // The queue re-submits a TaskDetail per stage; a pack mid-flight must survive the sweep.
        val schedule = schedule(listOf(modPack("packId", "fileId", ModPackStatus.GENERATING)))
        modpackRoot.resolve("fileId.zip").toFile().writeText("still here")

        sweep(schedule)

        verify(exactly = 0) { modpackService.deleteModpack(any()) }
        Assertions.assertTrue(modpackRoot.resolve("fileId.zip").toFile().exists())
    }

    @Test
    fun aModpackRowWithoutAFileIdDoesNotAbortTheSweep() {
        // modpack.fileID!! took the whole nightly pass down before anything was examined.
        val schedule = schedule(listOf(ModPack().apply { assignEntityId(this, "noFile") }, modPack("packId", "fileId")))
        modpackRoot.resolve("fileId.zip").toFile().writeText("still here")

        sweep(schedule)

        verify(exactly = 1) { modpackService.deleteModpack("noFile") }
        verify(exactly = 0) { modpackService.deleteModpack("packId") }
    }

    @Test
    fun aServerPackRowWithoutAFileIdDoesNotAbortTheSweep() {
        // A server pack has no fileID until its generation finishes, so serverpack.fileID!! turns any
        // pack still in flight at midnight into an exception that ends the pass.
        val inFlight = ServerPack(0, null, null, "pack", null, "packId")
            .apply { assignEntityId(this, "inFlight") }
        val schedule = schedule(listOf(modPack("packId", "fileId")), listOf(inFlight))
        modpackRoot.resolve("fileId.zip").toFile().writeText("still here")
        every { modpackService.getByServerPack(any<ServerPack>()) } returns Optional.empty()
        every { serverPackRepository.delete(any()) } returns Unit

        Assertions.assertDoesNotThrow { sweep(schedule) }
    }

    /** A server pack whose archive is gone is taken off its modpack, field by field, and deleted. */
    @Test
    fun aServerPackWhoseArchiveIsGoneIsTakenOffItsModpackAndDeleted() {
        val owner = modPack("packId", "fileId")
        val gone = ServerPack(0, null, "goneFile", "pack", null, "packId").apply { assignEntityId(this, "gone") }
        val schedule = schedule(listOf(owner), listOf(gone))
        modpackRoot.resolve("fileId.zip").toFile().writeText("still here")
        every { modpackService.getByServerPack(gone) } returns Optional.of(owner)
        justRun { modpackService.removeServerPack(any(), any()) }
        every { serverPackRepository.delete(any()) } returns Unit

        sweep(schedule)

        verify(exactly = 1) { modpackService.removeServerPack("packId", gone) }
        verify(exactly = 1) { serverPackRepository.delete(gone) }
    }
}
