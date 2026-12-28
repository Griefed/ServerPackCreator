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
package de.griefed.serverpackcreator.app.web.integration

import com.fasterxml.jackson.databind.ObjectMapper
import de.griefed.serverpackcreator.app.web.WebService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.server.PathContainer
import org.springframework.web.bind.annotation.RequestMethod
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * Every route under `/api/` that takes a write refuses one sent from another site. The cross-site guard names its routes,
 * so this asks the application's own mappings which routes take a write, and fails for one the guard does not cover.
 * It needs no database, the refusal coming before any, so it runs wherever the webservice starts.
 */
@SpringBootTest(
    classes = [WebService::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "de.griefed.serverpackcreator.spring.schedules.database.cleanup=-",
        "de.griefed.serverpackcreator.spring.schedules.files.cleanup=-",
        "de.griefed.serverpackcreator.spring.schedules.reset=-",
        "de.griefed.serverpackcreator.spring.schedules.versions.refresh=-",
        "spring.autoconfigure.exclude=de.flapdoodle.embed.mongo.spring.autoconfigure.EmbeddedMongoAutoConfiguration"
    ]
)
internal class CrossSiteCoverageIT {

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private lateinit var mappings: RequestMappingHandlerMapping

    @Value("\${local.server.port}")
    private var port: Int = 0

    private val http: HttpClient = HttpClient.newHttpClient()
    private val json = ObjectMapper()

    @Test
    fun everyApiRouteTakingAWriteRefusesOneFromAnotherSite() {
        val writes = mappings.handlerMethods.keys.flatMap { mapping ->
            val methods = mapping.methodsCondition.methods.ifEmpty { RequestMethod.entries.toSet() } - SAFE_METHODS
            mapping.pathPatternsCondition?.patterns.orEmpty()
                .filter { pattern -> pattern.patternString.startsWith("/api/") }
                .flatMap { pattern -> methods.map { method -> method to pattern } }
        }
        val routes = writes.map { (_, pattern) -> pattern.patternString }
        assertTrue(
            routes.containsAll(listOf("/api/v2/modpacks/upload", "/api/v2/modpacks/generate")) &&
                    routes.any { it.startsWith("/api/v2/serverpacks/vote/") },
            "the mappings named no known write route: $routes"
        )

        for ((method, pattern) in writes) {
            val path = pattern.patternString.replace(Regex("\\{[^}]*}"), "1")
            assertTrue(pattern.matches(PathContainer.parsePath(path)), "$path is no request ${pattern.patternString} serves")
            val answer = http.send(
                HttpRequest.newBuilder(URI("http://localhost:$port$path"))
                    .timeout(Duration.ofSeconds(30))
                    .method(method.name, HttpRequest.BodyPublishers.noBody())
                    .header("Sec-Fetch-Site", "cross-site")
                    .build(),
                HttpResponse.BodyHandlers.ofString()
            )

            assertEquals(403, answer.statusCode(), "$method ${pattern.patternString} answered: ${answer.body()}")
            assertEquals("CROSS_SITE", json.readTree(answer.body())["rejection"]?.asText(), "$method ${pattern.patternString}")
        }
    }

    private companion object {
        val SAFE_METHODS = setOf(RequestMethod.GET, RequestMethod.HEAD, RequestMethod.OPTIONS, RequestMethod.TRACE)
    }
}
