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
package de.griefed.serverpackcreator.app.web.generation

import de.griefed.serverpackcreator.app.web.upload.HourlyLimiter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.data.mongodb.core.convert.MongoCustomConversions
import org.springframework.data.mongodb.core.index.MongoPersistentEntityIndexResolver
import org.springframework.data.mongodb.core.mapping.MongoMappingContext

/**
 * The indexes [GenerationAdmission] declares, as Spring Data resolves them for `DeclaredIndexCreator`: admissions expire
 * after exactly the window the limiter counts, and are looked up by client key.
 */
class GenerationAdmissionIndexTest {

    private fun declaredIndexes() = MongoMappingContext().let { context ->
        context.setSimpleTypeHolder(MongoCustomConversions(emptyList<Any>()).simpleTypeHolder)
        context.setInitialEntitySet(setOf(GenerationAdmission::class.java))
        context.afterPropertiesSet()
        MongoPersistentEntityIndexResolver(context)
            .resolveIndexFor(context.getRequiredPersistentEntity(GenerationAdmission::class.java).typeInformation)
            .toList()
    }

    @Test
    fun anAdmissionExpiresAfterTheWindowTheLimiterCounts() {
        val expiring = declaredIndexes().filter { it.indexOptions.containsKey("expireAfterSeconds") }
        assertEquals(listOf(setOf("at")), expiring.map { it.indexKeys.keys }, "the expiring indexes")
        assertEquals(
            HourlyLimiter.WINDOW.seconds,
            (expiring.single().indexOptions["expireAfterSeconds"] as Number).toLong()
        )
    }

    @Test
    fun admissionsAreLookedUpByClientKeyThroughAnIndex() {
        val keys = declaredIndexes().map { it.indexKeys.keys }
        assertTrue(keys.contains(setOf("clientKey")), "declared indexes: $keys")
    }
}
