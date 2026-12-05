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
package de.griefed.serverpackcreator.api.utilities.common

import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Pins that [deleteQuietly] deletes nothing for an empty path, which Java 25 reads as the working directory. The call
 * runs in a JVM of its own whose working directory is a scratch directory, so an unguarded run empties that
 * directory and never this module's.
 */
class DeleteQuietlyEmptyPathTest {

    @Test
    fun anEmptyPathDeletesNothing(@TempDir workingDirectory: File) {
        val sentinel = File(workingDirectory, "sentinel.txt").apply { writeText("keep") }
        val nested = File(workingDirectory, "nested/sentinel.txt").apply {
            parentFile.mkdirs()
            writeText("keep")
        }

        val probe = ProcessBuilder(
            ProcessHandle.current().info().command().orElseThrow(),
            "-cp", System.getProperty("java.class.path"),
            EmptyPathDeleteProbe::class.java.name
        ).directory(workingDirectory).redirectErrorStream(true).start()
        Assertions.assertTrue(probe.waitFor(60, TimeUnit.SECONDS), "the probe did not finish")
        val output = probe.inputStream.bufferedReader().readText()

        Assertions.assertEquals("deleted=false", output.trim().lines().last(), output)
        Assertions.assertTrue(sentinel.isFile, "deleting an empty path deleted a file in the working directory")
        Assertions.assertTrue(nested.isFile, "deleting an empty path deleted a directory in the working directory")
    }
}

/** Calls [deleteQuietly] on an empty path in whatever working directory its JVM was started in. */
object EmptyPathDeleteProbe {
    @JvmStatic
    fun main(args: Array<String>) {
        println("deleted=${File("").deleteQuietly()}")
    }
}
