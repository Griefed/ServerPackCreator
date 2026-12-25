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
package de.griefed.serverpackcreator.app.web.reset

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider
import org.springframework.core.type.filter.AnnotationTypeFilter
import org.springframework.data.mongodb.core.mapping.Document

/**
 * Every stored document type must be on exactly one of [ResetCollections]' lists. A new `@Document` class fails this
 * until someone decides whether a reset deletes it or keeps it, which is the point: a collection that is quietly wiped
 * hands every banned address a clean slate, and one that is quietly kept is data the reset promised to remove.
 */
class ResetCollectionsTest {

    /** Every `@Document` class under ServerPackCreator's packages, by class name. */
    private fun documentClasses(): Set<String> {
        val scanner = ClassPathScanningCandidateComponentProvider(false)
        scanner.addIncludeFilter(AnnotationTypeFilter(Document::class.java))
        return scanner.findCandidateComponents("de.griefed.serverpackcreator").mapNotNull { it.beanClassName }.toSet()
    }

    @Test
    fun everyStoredDocumentIsEitherWipedOrKept() {
        val decided = (ResetCollections.WIPE + ResetCollections.KEEP).map { it.name }.toSet()
        val found = documentClasses()

        assertTrue(found.isNotEmpty(), "the scan found no @Document class at all, so it checks nothing")
        assertEquals(
            emptySet<String>(), found - decided,
            "decide whether a reset wipes or keeps these, and add them to ResetCollections"
        )
        assertEquals(emptySet<String>(), decided - found, "ResetCollections names classes that are not documents")
    }

    @Test
    fun noDocumentIsBothWipedAndKept() {
        assertEquals(emptySet<Class<*>>(), ResetCollections.WIPE.intersect(ResetCollections.KEEP.toSet()))
    }
}
