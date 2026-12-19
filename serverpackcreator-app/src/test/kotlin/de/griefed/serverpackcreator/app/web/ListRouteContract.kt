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

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.springframework.data.domain.ScrollPosition
import org.springframework.data.domain.Sort
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.test.web.servlet.result.MockMvcResultMatchers
import java.util.Date

/**
 * The promise every list route makes, checked through MockMvc against a strict service double that records each window
 * it is asked for and answers 250 rows in all: the first window by default, the list's total, a query-only link to the
 * next window whose cursor reaches the query as the keys it named, in the route's [order], and a 400 before any query for
 * a size out of range or malformed, a page number, a cursor that is not one, or a parameter given twice.
 */
internal fun MockMvc.assertListRoute(path: String, asked: List<Scroll>, order: Sort) {
    val first = perform(MockMvcRequestBuilders.get(path))
        .andExpect(MockMvcResultMatchers.status().isOk)
        .andExpect(MockMvcResultMatchers.header().string("X-Total-Count", "250"))
        .andReturn().response.getHeader("Link").orEmpty()
    assertEquals(Scroll(ScrollPosition.keyset(), 100, order), asked.last(), "the first window of $path")
    assertTrue(first.startsWith("<?size=100>; rel=\"first\""), "the first link of $path: $first")
    val next = checkNotNull(Regex("<(\\?after=[^&>]+&size=100)>; rel=\"next\"").find(first)) { "the next link of $path: $first" }
        .groupValues[1]

    perform(MockMvcRequestBuilders.get("$path${next.replace("size=100", "size=10")}"))
        .andExpect(MockMvcResultMatchers.status().isOk)
    assertEquals(Scroll(ScrollPosition.forward(lastKeys(order)), 10, order), asked.last(), "the window after a cursor of $path")

    val queried = asked.size
    for (refused in listOf(
        "size=0", "size=-1", "size=101", "size=abc", "page=0", "after=not-a-cursor", "after=", "size=5&size=6",
        "${next.removePrefix("?")}&${next.removePrefix("?")}"
    )) {
        perform(MockMvcRequestBuilders.get("$path?$refused")).andExpect(MockMvcResultMatchers.status().isBadRequest)
    }
    assertEquals(queried, asked.size, "a refused window of $path reached the query")
}

/**
 * A window of [total] rows as a database answers [scroll]: as many rows as fit, each made by [row], and the keys of
 * [lastKeys] as the next window's start while rows remain past the first window.
 */
internal fun <T : Any> pageOf(scroll: Scroll, total: Long, row: (Int) -> T): Rows<T> {
    val count = minOf(total, scroll.size.toLong()).toInt()
    val next = if (total > scroll.size && scroll.position.isInitial) ScrollPosition.forward(lastKeys(scroll.sort)) else null
    return Rows(List(count) { index -> row(index) }, total, scroll, next)
}

/** The sort keys of a window's last row as the double names them: its string for the id, a moment for every date. */
private fun lastKeys(order: Sort): Map<String, Any> = order.associate { sorted ->
    sorted.property to if (sorted.property == "id") "6b268e0682d7bb68b99ca470" else Date(1_765_000_000_000)
}
