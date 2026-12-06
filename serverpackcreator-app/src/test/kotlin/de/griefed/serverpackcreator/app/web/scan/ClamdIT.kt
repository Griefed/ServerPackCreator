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

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Duration
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * [ClamdClient] against a real clamd, named by `SPC_TEST_CLAMD` as `host:port`; skipped when it is unset, and a
 * skipped run has checked none of this. Nobody supplies it in CI; start one by hand as
 * `serverpackcreator-app/CLAUDE.md` describes.
 *
 * The EICAR test file is put together here from two halves: the whole string committed to the repository would trip the
 * antivirus on developer machines and CI hosts.
 */
@EnabledIfEnvironmentVariable(named = "SPC_TEST_CLAMD", matches = "[^:]+:\\d+")
class ClamdIT {
    private val address = System.getenv("SPC_TEST_CLAMD").orEmpty()
    private val client = ClamdClient(
        address.substringBeforeLast(':'), address.substringAfterLast(':').toIntOrNull() ?: 3310, Duration.ofMinutes(5)
    )

    private val firstHalf = "X5O!P%@AP[4\\PZX54(P^)7CC)7}\$EICAR-STANDARD-ANTI"
    private val secondHalf = "VIRUS-TEST-FILE!\$H+H*"

    private fun eicar(): ByteArray = listOf(firstHalf, secondHalf).joinToString("").toByteArray(Charsets.US_ASCII)

    private fun zipped(name: String, content: ByteArray): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            zip.putNextEntry(ZipEntry(name))
            zip.write(content)
            zip.closeEntry()
        }
        return bytes.toByteArray()
    }

    private fun scan(content: ByteArray): ScanOutcome = ScanOutcome.of(client.scan(ByteArrayInputStream(content)))

    @Test
    fun clamdAnswersPing() {
        assertTrue(client.ping())
    }

    @Test
    fun aHarmlessArchiveIsClean() {
        assertEquals(ScanOutcome.Clean, scan(zipped("config/mod.toml", "key = \"value\"".toByteArray())))
    }

    @Test
    fun theEicarTestFileIsAThreat() {
        assertEquals(68, eicar().size, "the two halves do not make the 68-byte test file")

        val outcome = scan(eicar())

        assertInstanceOf(ScanOutcome.Threat::class.java, outcome)
    }

    @Test
    fun theEicarTestFileInsideAModpackArchiveIsAThreat() {
        assertInstanceOf(ScanOutcome.Threat::class.java, scan(zipped("mods/innocent.jar", eicar())))
    }
}
