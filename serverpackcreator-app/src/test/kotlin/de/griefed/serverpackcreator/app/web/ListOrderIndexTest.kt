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

import de.griefed.serverpackcreator.app.web.modpack.ModPack
import de.griefed.serverpackcreator.app.web.modpack.ModPackDownload
import de.griefed.serverpackcreator.app.web.modpack.ModPackService
import de.griefed.serverpackcreator.app.web.serverpack.ServerPack
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackDownload
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackService
import de.griefed.serverpackcreator.app.web.serverpack.runconfiguration.RunConfigurationService
import de.griefed.serverpackcreator.app.web.stats.downloads.DownloadStatsService
import de.griefed.serverpackcreator.app.web.task.EventService
import de.griefed.serverpackcreator.app.web.task.QueueEvent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.convert.MongoCustomConversions
import org.springframework.data.mongodb.core.index.MongoPersistentEntityIndexResolver
import org.springframework.data.mongodb.core.mapping.MongoMappingContext

/**
 * Every list route's order is backed by an index declared on its entity, so MongoDB reads a page in order from the index
 * instead of sorting the collection. The index begins with the route's filter when it has one, then follows the order's
 * fields and directions, the id last.
 */
internal class ListOrderIndexTest {

    /** The keys of every index [type] declares, in order, as Spring Data resolves them for `DeclaredIndexCreator`. */
    private fun declaredKeys(type: Class<*>): List<List<Pair<String, Int>>> = MongoMappingContext().let { context ->
        context.setSimpleTypeHolder(MongoCustomConversions(emptyList<Any>()).simpleTypeHolder)
        context.setInitialEntitySet(setOf(type))
        context.afterPropertiesSet()
        MongoPersistentEntityIndexResolver(context)
            .resolveIndexFor(context.getRequiredPersistentEntity(type).typeInformation)
            .map { index -> index.indexKeys.entries.map { (key, direction) -> key to (direction as Number).toInt() } }
    }

    /** Asserts that [type] declares an index serving [order] after an equality on [filter]. */
    private fun assertServed(type: Class<*>, order: Sort, filter: String? = null) {
        val wanted = listOfNotNull(filter?.let { it to 1 }) +
                order.map { field -> (if (field.property == "id") "_id" else field.property) to (if (field.isAscending) 1 else -1) }
        val declared = declaredKeys(type)
        assertTrue(wanted in declared, "${type.simpleName}: no index $wanted among $declared")
    }

    @Test
    fun theModpackAndServerPackListsAreServedByAnIndex() {
        assertServed(ModPack::class.java, ModPackService.ORDER)
        assertServed(ServerPack::class.java, ServerPackService.ORDER)
    }

    @Test
    fun everyEventListIsServedByAnIndex() {
        for (filter in listOf(null, "modPackId", "serverPackId", "status")) {
            assertServed(QueueEvent::class.java, EventService.ORDER, filter)
        }
    }

    /** A pack's history filters on its `@DBRef`, which an index serves by its whole value. */
    @Test
    fun everyDownloadHistoryIsServedByAnIndex() {
        for (filter in listOf(null, "modPack")) {
            assertServed(ModPackDownload::class.java, DownloadStatsService.HISTORY_ORDER, filter)
        }
        for (filter in listOf(null, "serverPack")) {
            assertServed(ServerPackDownload::class.java, DownloadStatsService.HISTORY_ORDER, filter)
        }
    }

    /** The run configurations are listed by id alone, which MongoDB's own `_id` index serves. */
    @Test
    fun theRunConfigurationListIsServedByTheIdIndex() {
        assertEquals(listOf(Sort.Order.desc("id")), RunConfigurationService.ORDER.toList())
    }
}
