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

import de.griefed.serverpackcreator.app.web.modpack.ModPackController
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackController
import de.griefed.serverpackcreator.app.web.serverpack.runconfiguration.RunConfigurationController
import de.griefed.serverpackcreator.app.web.stats.StatsController
import de.griefed.serverpackcreator.app.web.task.EventController
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.web.bind.annotation.RequestParam

/**
 * The generated API description declares a list route's paging only where the route carries [PagedList], so every route
 * that takes the paging `size` carries it, and nothing else does.
 */
class PagedListTest {

    @Test
    fun everyRouteThatPagesCarriesPagedListAndNoOtherDoes() {
        val methods = listOf(
            ModPackController::class.java, ServerPackController::class.java, RunConfigurationController::class.java,
            StatsController::class.java, EventController::class.java
        ).flatMap { controller -> controller.declaredMethods.toList() }
        val paging = methods.filter { method ->
            method.parameters.any { parameter ->
                parameter.getAnnotation(RequestParam::class.java)?.defaultValue == Paging.DEFAULT_SIZE_TEXT
            }
        }.map { "${it.declaringClass.simpleName}.${it.name}" }.toSortedSet()
        val annotated = methods.filter { it.isAnnotationPresent(PagedList::class.java) }
            .map { "${it.declaringClass.simpleName}.${it.name}" }.toSortedSet()

        assertEquals(paging, annotated)
        assertEquals(19, paging.size, "the list routes counted: $paging")
    }
}
