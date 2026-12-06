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

import org.junit.jupiter.api.Assertions.assertTrue
import java.io.File
import java.nio.file.Path

/**
 * The shipped `serverpackcreator.properties`, copied out of the classpath into [directory]. `-api`'s jar and its other
 * artefacts can each carry a copy; they must agree, or there is no single shipped default to test against. This
 * module's test copy, which shadows them, is left out.
 */
internal fun shippedProperties(directory: Path): File {
    val shipped = object {}.javaClass.classLoader.getResources("serverpackcreator.properties").toList()
        .filter { url -> !url.toString().contains("/resources/test/") }
    val contents = shipped.map { url -> url.openStream().use { it.readBytes() } }
    assertTrue(contents.isNotEmpty(), "no shipped serverpackcreator.properties on the classpath")
    assertTrue(contents.all { it.contentEquals(contents.first()) }, "the shipped copies differ: $shipped")
    return directory.resolve("shipped-serverpackcreator.properties").toFile().apply { writeBytes(contents.first()) }
}
