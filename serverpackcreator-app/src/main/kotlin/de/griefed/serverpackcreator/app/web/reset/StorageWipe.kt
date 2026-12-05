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

import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/**
 * Empties one web storage directory, refusing any directory that could stand for more than that storage: a link, one
 * not strictly inside ServerPackCreator's home, or one that is or contains the user's home.
 *
 * The rails are judged on real paths, so `..` and links are resolved before anything is compared. Inside an accepted
 * directory nothing is followed: a link is deleted as a link, and its target is never touched.
 */
class StorageWipe(private val userHome: Path = Path.of(System.getProperty("user.home"))) {

    /** Delete everything inside [directory], which must lie strictly inside [dataRoot]. The directory itself stays. */
    fun wipe(directory: Path, dataRoot: Path): DirectoryWipe {
        if (Files.isSymbolicLink(directory)) {
            return DirectoryWipe(directory, 0, "it is a symbolic link")
        }
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            return DirectoryWipe(directory, 0)
        }
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            return DirectoryWipe(directory, 0, "it is not a directory")
        }
        val real = try {
            directory.toRealPath()
        } catch (failure: IOException) {
            return DirectoryWipe(directory, 0, "it could not be resolved: ${failure.message}")
        }
        refusalFor(real, dataRoot)?.let { reason -> return DirectoryWipe(directory, 0, reason) }

        val failures = mutableListOf<String>()
        var removed = 0
        val entries = try {
            Files.newDirectoryStream(real).use { stream -> stream.toList() }
        } catch (failure: IOException) {
            return DirectoryWipe(directory, 0, null, listOf("$real: ${failure.message}"))
        }
        for (entry in entries) {
            val entryFailures = deleteTree(entry)
            if (entryFailures.isEmpty()) {
                removed++
            } else {
                failures += entryFailures
            }
        }
        return DirectoryWipe(directory, removed, null, failures)
    }

    private fun refusalFor(real: Path, dataRoot: Path): String? {
        val root = resolved(dataRoot)
        val users = resolved(userHome)
        return when {
            real.parent == null -> "it is a filesystem root"
            users.startsWith(real) -> "it is, or contains, the user's home $users"
            real == root || !real.startsWith(root) -> "it is not strictly inside ServerPackCreator's home $root"
            else -> null
        }
    }

    /** [path] with links and `..` resolved, or as close to that as the filesystem allows when it does not exist. */
    private fun resolved(path: Path): Path = try {
        path.toRealPath()
    } catch (_: IOException) {
        // A home that does not exist cannot be inside anything; its normalised form is still the right comparison.
        path.toAbsolutePath().normalize()
    }

    /** Delete [entry] and everything under it without following a link, returning what could not be deleted. */
    private fun deleteTree(entry: Path): List<String> {
        val failures = mutableListOf<String>()
        Files.walkFileTree(entry, object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
                delete(file, failures)
                return FileVisitResult.CONTINUE
            }

            override fun visitFileFailed(file: Path, failure: IOException): FileVisitResult {
                failures += "$file: ${failure.message}"
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(directory: Path, failure: IOException?): FileVisitResult {
                if (failure != null) {
                    failures += "$directory: ${failure.message}"
                }
                delete(directory, failures)
                return FileVisitResult.CONTINUE
            }
        })
        return failures
    }

    private fun delete(path: Path, failures: MutableList<String>) {
        try {
            Files.delete(path)
        } catch (failure: IOException) {
            failures += "$path: ${failure.javaClass.simpleName} ${failure.message}"
        }
    }
}
