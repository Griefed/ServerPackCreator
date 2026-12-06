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
package de.griefed.serverpackcreator.app.web

import de.griefed.serverpackcreator.app.web.scan.admittingScreening
import de.griefed.serverpackcreator.app.web.maintenance.MaintenanceGate
import de.griefed.serverpackcreator.app.web.modpack.ModPack
import de.griefed.serverpackcreator.app.web.modpack.ModPackController
import de.griefed.serverpackcreator.app.web.modpack.ModPackService
import de.griefed.serverpackcreator.app.web.serverpack.ServerPack
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackController
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackService
import de.griefed.serverpackcreator.app.web.serverpack.runconfiguration.RunConfigurationService
import de.griefed.serverpackcreator.app.web.task.TaskExecutionServiceImpl
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.core.io.ByteArrayResource
import org.springframework.core.io.FileSystemResource
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockMultipartFile
import java.io.File
import java.nio.file.Path
import java.util.Optional

/**
 * Guards that an archive is never carried through the heap on its way in or out.
 *
 * `spring.servlet.multipart.max-file-size` ships at **5000MB**, and a Java array cannot hold more than
 * about 2 GB — so any path that materialises a whole modpack as a `ByteArray` is an OutOfMemoryError
 * on a large pack, and several concurrent medium ones. These call the controllers directly rather than
 * through MockMvc, because the point is what the controller itself touches.
 */
class ArchiveStreamingTest {

    @TempDir
    lateinit var tempDir: Path

    private val modpackService: ModPackService = mockk()
    private val serverPackService: ServerPackService = mockk()
    private val runConfigurationService: RunConfigurationService = mockk()
    private val taskExecutionService: TaskExecutionServiceImpl = mockk()

    /** An archive on disk, standing in for a stored modpack or server pack. */
    private fun archive(): File = tempDir.resolve("archive.zip").toFile().apply { writeBytes(ByteArray(64) { 4 }) }

    @Test
    fun downloadingAModpackStreamsTheArchiveInsteadOfCopyingItIntoTheHeap() {
        val controller = ModPackController(
            modpackService, runConfigurationService, taskExecutionService, MaintenanceGate(), admittingScreening()
        )
        val modpack = ModPack().apply { assignEntityId(this, "known"); name = "Test Pack" }
        every { modpackService.getModpack("known") } returns Optional.of(modpack)
        every { modpackService.getModPackArchive(modpack) } returns Optional.of(archive())
        every { modpackService.updateDownloadStats(any()) } returns Optional.of(modpack)

        val body = controller.downloadModpack("known").body

        Assertions.assertFalse(body is ByteArrayResource, "the whole archive was read into memory to serve it")
        Assertions.assertInstanceOf(FileSystemResource::class.java, body)
    }

    @Test
    fun downloadingAServerPackStreamsTheArchiveInsteadOfCopyingItIntoTheHeap() {
        val controller = ServerPackController(serverPackService, modpackService)
        val serverPack = ServerPack(0, null, "fileId", "pack", "sha", "modpackId")
            .apply { assignEntityId(this, "known") }
        every { serverPackService.getServerPack("known") } returns Optional.of(serverPack)
        every { serverPackService.getServerPackArchive(serverPack) } returns Optional.of(archive())
        every { serverPackService.updateDownloadStats("known") } returns Optional.of(serverPack)

        val body = controller.downloadServerPack("known").body

        Assertions.assertFalse(body is ByteArrayResource, "the whole archive was read into memory to serve it")
        Assertions.assertInstanceOf(FileSystemResource::class.java, body)
    }

    @Test
    fun rejectingAnEmptyUploadDoesNotReadTheUploadIntoMemory() {
        // `file.size == 0L` already answers "is this empty". Calling getBytes() as well materialises
        // the entire upload, and does so on every non-empty upload because of the || short-circuit.
        val controller = ModPackController(
            modpackService, runConfigurationService, taskExecutionService, MaintenanceGate(), admittingScreening()
        )
        val upload = object : MockMultipartFile("file", "pack.zip", "application/zip", ByteArray(8)) {
            override fun getBytes(): ByteArray =
                throw AssertionError("the controller read the whole upload into memory to check it was not empty")
        }

        // Empty version fields, so the guard short-circuits before any service is touched.
        val response = controller.uploadModPack(upload, "", "", "", "", "", "", MockHttpServletRequest())

        Assertions.assertTrue(response.statusCode.is4xxClientError)
    }

    @Test
    fun aHostileUploadNameCannotBreakOutOfTheContentDispositionHeader() {
        // ModPack.name is the upload's own filename, preserved verbatim on purpose -- landingName strips
        // path separators and nothing else. Interpolating it into a quoted header lets a `"` close the
        // string early and a `;` append a parameter, on a route with no authentication and CORS "*".
        val controller = ModPackController(
            modpackService, runConfigurationService, taskExecutionService, MaintenanceGate(), admittingScreening()
        )
        val modpack = ModPack().apply {
            assignEntityId(this, "known")
            name = """evil".zip"; filename="other.exe"""
        }
        every { modpackService.getModpack("known") } returns Optional.of(modpack)
        every { modpackService.getModPackArchive(modpack) } returns Optional.of(archive())
        every { modpackService.updateDownloadStats(any()) } returns Optional.of(modpack)

        val disposition = controller.downloadModpack("known").headers.getFirst(HttpHeaders.CONTENT_DISPOSITION)!!

        // Asserted on the RAW header, not on a parse. Spring's own ContentDisposition.parse is lenient
        // and recovers the same filename from the escaped and the unescaped form alike -- measured -- so
        // a round-trip assertion here passes against the very injection it is meant to catch. What
        // actually differs is the bytes on the wire: a correctly quoted value escapes its quotes, so
        // after removing the escaped pairs exactly two quote characters remain, the opening and closing.
        val unescaped = disposition.replace("\\\"", "").count { it == '"' }
        Assertions.assertEquals(
            2, unescaped,
            "the value carries unescaped quotes, so a reader sees more than one filename: $disposition"
        )
    }

    @Test
    fun aNonAsciiUploadNameReachesTheDownloaderIntact() {
        // Tomcat writes headers as ISO-8859-1 and drops one it cannot encode, so a `™` in the upload's name
        // lost the whole header. Pure ASCII on the wire, the exact name through RFC 5987's `filename*`.
        val controller = ModPackController(
            modpackService, runConfigurationService, taskExecutionService, MaintenanceGate(), admittingScreening()
        )
        val name = "Prominence™ II: Hasturian Era.zip"
        val modpack = ModPack().apply {
            assignEntityId(this, "known")
            this.name = name
        }
        every { modpackService.getModpack("known") } returns Optional.of(modpack)
        every { modpackService.getModPackArchive(modpack) } returns Optional.of(archive())
        every { modpackService.updateDownloadStats(any()) } returns Optional.of(modpack)

        val disposition = controller.downloadModpack("known").headers.getFirst(HttpHeaders.CONTENT_DISPOSITION)!!

        Assertions.assertTrue(disposition.all { it.code < 128 }, "the header is not pure ASCII: $disposition")
        Assertions.assertEquals(name, ContentDisposition.parse(disposition).filename)
    }

    @Test
    fun downloadingServesTheArchivesActualBytesAndLength() {
        val controller = ModPackController(
            modpackService, runConfigurationService, taskExecutionService, MaintenanceGate(), admittingScreening()
        )
        val modpack = ModPack().apply { assignEntityId(this, "known"); name = "Test Pack" }
        val file = archive()
        every { modpackService.getModpack("known") } returns Optional.of(modpack)
        every { modpackService.getModPackArchive(modpack) } returns Optional.of(file)
        every { modpackService.updateDownloadStats(any()) } returns Optional.of(modpack)

        val response = controller.downloadModpack("known")

        Assertions.assertEquals(file.length(), response.headers.contentLength)
        Assertions.assertArrayEquals(
            file.readBytes(), response.body!!.inputStream.use { it.readBytes() },
            "the bytes served are not the archive's"
        )
    }
}
