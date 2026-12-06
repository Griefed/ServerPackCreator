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
package de.griefed.serverpackcreator.app.web.upload

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.data.mongodb.core.convert.MongoCustomConversions
import org.springframework.data.mongodb.core.index.MongoPersistentEntityIndexResolver
import org.springframework.data.mongodb.core.mapping.MongoMappingContext

/**
 * The indexes [UploadBan] declares, as Spring Data resolves them for `DeclaredIndexCreator`: a ban document expires at
 * its own `until`, and there is one per client key.
 */
class UploadBanIndexTest {

    private fun declaredIndexes() = MongoMappingContext().let { context ->
        context.setSimpleTypeHolder(MongoCustomConversions(emptyList<Any>()).simpleTypeHolder)
        context.setInitialEntitySet(setOf(UploadBan::class.java))
        context.afterPropertiesSet()
        MongoPersistentEntityIndexResolver(context)
            .resolveIndexFor(context.getRequiredPersistentEntity(UploadBan::class.java).typeInformation)
            .toList()
    }

    @Test
    fun aBanExpiresAtItsOwnEnd() {
        val expiring = declaredIndexes().filter { it.indexOptions.containsKey("expireAfterSeconds") }

        assertEquals(listOf(setOf("until")), expiring.map { it.indexKeys.keys }, "the expiring indexes")
        assertEquals(0L, (expiring.single().indexOptions["expireAfterSeconds"] as Number).toLong())
    }

    @Test
    fun thereIsOneBanPerClientKey() {
        val byKey = declaredIndexes().filter { it.indexKeys.keys == setOf("clientKey") }

        assertEquals(1, byKey.size, "indexes on clientKey: $byKey")
        assertTrue(byKey.single().indexOptions["unique"] == true, "the clientKey index is not unique")
    }
}
