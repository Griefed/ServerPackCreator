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

import org.hamcrest.Matchers.containsString
import org.junit.jupiter.api.Assertions.assertEquals
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.test.web.servlet.result.MockMvcResultMatchers

/**
 * The promise every list route makes, checked through MockMvc against a strict service double that records each page it
 * is asked for and answers 250 rows in all: the default page, a requested page and size reaching the query in the
 * route's [order], the collection's total and its next page, and a 400 before any query for a page or size out of range
 * or malformed.
 */
internal fun MockMvc.assertListRoute(path: String, asked: List<Pageable>, order: Sort) {
    perform(MockMvcRequestBuilders.get(path))
        .andExpect(MockMvcResultMatchers.status().isOk)
        .andExpect(MockMvcResultMatchers.header().string("X-Total-Count", "250"))
        .andExpect(MockMvcResultMatchers.header().string("Link", containsString("<$path?page=1&size=100>; rel=\"next\"")))
    assertEquals(PageRequest.of(0, 100, order), asked.last(), "the default page of $path")

    perform(MockMvcRequestBuilders.get("$path?page=2&size=10")).andExpect(MockMvcResultMatchers.status().isOk)
    assertEquals(PageRequest.of(2, 10, order), asked.last(), "a requested page of $path")

    val queried = asked.size
    for (refused in listOf("size=0", "size=-1", "size=101", "size=abc", "page=-1", "page=x")) {
        perform(MockMvcRequestBuilders.get("$path?$refused")).andExpect(MockMvcResultMatchers.status().isBadRequest)
    }
    assertEquals(queried, asked.size, "a refused page of $path reached the query")
}

/** A page of [total] rows as a database answers [pageable]: only as many rows as are left, each made by [row]. */
internal fun <T : Any> pageOf(pageable: Pageable, total: Long, row: (Int) -> T): Page<T> {
    val count = (total - pageable.offset).coerceIn(0, pageable.pageSize.toLong()).toInt()
    return PageImpl(List(count) { index -> row(pageable.offset.toInt() + index) }, pageable, total)
}
