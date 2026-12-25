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

import de.griefed.serverpackcreator.app.web.WebService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.test.context.SpringBootTest
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * A blacklisted address is refused however a request spells an API path. The address ban reads the path the container
 * routes by, so this asks a real Tomcat whether a doubled slash, a dot segment and a parent segment reach the ban as the
 * API they reach as a route. It needs no database, since the blacklist answers from memory, so it runs wherever the
 * webservice starts.
 */
@SpringBootTest(
    classes = [WebService::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "de.griefed.serverpackcreator.spring.schedules.database.cleanup=-",
        "de.griefed.serverpackcreator.spring.schedules.files.cleanup=-",
        "de.griefed.serverpackcreator.spring.schedules.reset=-",
        "de.griefed.serverpackcreator.spring.schedules.versions.refresh=-",
        "de.griefed.serverpackcreator.spring.security.ip-blacklist=127.0.0.1,::1",
        "spring.autoconfigure.exclude=de.flapdoodle.embed.mongo.spring.autoconfigure.EmbeddedMongoAutoConfiguration"
    ]
)
internal class AddressBanNormalisationIT {

    @Value("\${local.server.port}")
    private var port: Int = 0

    private val http: HttpClient = HttpClient.newHttpClient()

    @Test
    fun aBlacklistedAddressIsRefusedHoweverARequestSpellsAnApiPath() {
        for (path in listOf(
            "/api/v2/modpacks/all",
            "//api/v2/modpacks/all",
            "/api//v2/modpacks/all",
            "/api/v2/./modpacks/all",
            "/elsewhere/../api/v2/modpacks/all"
        )) {
            val answer = http.send(
                HttpRequest.newBuilder(URI("http://localhost:$port$path")).timeout(Duration.ofSeconds(30)).GET().build(),
                HttpResponse.BodyHandlers.ofString()
            )

            assertEquals(403, answer.statusCode(), "$path answered ${answer.statusCode()}: ${answer.body()}")
            assertTrue(answer.body().contains("BLACKLISTED"), "$path: ${answer.body()}")
        }
    }
}
