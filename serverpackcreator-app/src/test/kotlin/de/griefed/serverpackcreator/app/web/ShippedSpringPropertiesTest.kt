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

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.io.File
import java.net.URL
import java.util.Properties

/**
 * Pins that every Spring Boot key the shipped configuration sets is one Boot binds: neither unknown to its
 * configuration metadata nor deprecated there. Boot ignores both kinds silently, so a setting that stopped applying
 * at an upgrade otherwise keeps looking configured. Reads Boot's own `spring-configuration-metadata.json` files off
 * the test classpath, so a Boot upgrade re-runs the question against the new metadata.
 */
class ShippedSpringPropertiesTest {

    @ParameterizedTest
    @ValueSource(strings = ["application.properties", "serverpackcreator.properties", DOCKER_DEFAULTS])
    fun everySpringKeyIsOneBootBinds(shippedFile: String) {
        val offenders = springKeysOf(shippedFile).mapNotNull { key ->
            val documented = metadata[key]
            when {
                documented == null && mapPrefixes.none { key.startsWith("$it.") } -> "$key (unknown to Spring Boot)"
                documented != null && documented.has("deprecation") -> {
                    val deprecation = documented.path("deprecation")
                    "$key (deprecated, level ${deprecation.path("level").asText("warning")}, replacement " +
                        "${deprecation.path("replacement").asText("none")})"
                }

                else -> null
            }
        }
        Assertions.assertTrue(offenders.isEmpty(), "$shippedFile sets keys Spring Boot does not bind: $offenders")
    }

    private fun springKeysOf(shippedFile: String): List<String> {
        val properties = Properties()
        shippedCopy(shippedFile).openStream().use { properties.load(it) }
        return properties.stringPropertyNames().filter { key -> SPRING_PREFIXES.any { key.startsWith(it) } }.sorted()
    }

    /**
     * The repository file for the Docker defaults; for the other two, the non-test copy on the classpath. `-api`'s
     * file can be there twice, as its jar and its processed resources, which is fine while both are the same bytes.
     */
    private fun shippedCopy(shippedFile: String): URL {
        if (shippedFile == DOCKER_DEFAULTS) {
            val file = File(shippedFile)
            Assertions.assertTrue(file.isFile, "expected the Docker defaults at ${file.absolutePath}")
            return file.toURI().toURL()
        }
        val copies = javaClass.classLoader.getResources(shippedFile).toList()
            .filterNot { it.path.contains("/resources/test/") || it.path.contains("/test-classes/") }
        Assertions.assertTrue(copies.isNotEmpty(), "found no non-test $shippedFile on the classpath")
        Assertions.assertEquals(
            1, copies.map { url -> url.openStream().use { it.readBytes().toList() } }.distinct().size,
            "the non-test copies of $shippedFile differ: $copies"
        )
        return copies.first()
    }

    private companion object {
        const val DOCKER_DEFAULTS = "../docker/root/defaults/serverpackcreator.properties"
        val SPRING_PREFIXES = listOf("server.", "spring.", "management.", "logging.")

        val metadataEntries: List<JsonNode> = listOf(
            "META-INF/spring-configuration-metadata.json",
            "META-INF/additional-spring-configuration-metadata.json"
        ).flatMap { name ->
            ShippedSpringPropertiesTest::class.java.classLoader.getResources(name).toList().flatMap { url ->
                url.openStream().use { ObjectMapper().readTree(it) }.path("properties").toList()
            }
        }
        val metadata: Map<String, JsonNode> = metadataEntries.associateBy { it.path("name").asText() }

        /** Map-typed properties such as `logging.level` accept any key beneath them. */
        val mapPrefixes: List<String> = metadataEntries
            .filter { it.path("type").asText().startsWith("java.util.Map") }
            .map { it.path("name").asText() }
    }
}
