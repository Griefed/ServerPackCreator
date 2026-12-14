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

import de.griefed.serverpackcreator.app.web.modpack.ModPack
import de.griefed.serverpackcreator.app.web.modpack.ModPackDownload
import de.griefed.serverpackcreator.app.web.serverpack.ServerPack
import de.griefed.serverpackcreator.app.web.serverpack.ServerPackDownload
import de.griefed.serverpackcreator.app.web.serverpack.customizing.RunConfiguration
import de.griefed.serverpackcreator.app.web.task.ErrorEntry
import de.griefed.serverpackcreator.app.web.task.QueueEvent
import de.griefed.serverpackcreator.app.web.generation.GenerationAdmission
import de.griefed.serverpackcreator.app.web.upload.UploadAdmission
import de.griefed.serverpackcreator.app.web.upload.UploadBan

/**
 * Which stored documents a reset deletes and which it keeps. An explicit allow-list rather than "everything": every
 * `@Document` class must appear in exactly one of the two, which `ResetCollectionsTest` enforces, so a new collection
 * forces a decision instead of being wiped or kept by accident.
 */
object ResetCollections {
    /** The packs, their run configurations, their download records and the queue's history. */
    val WIPE: List<Class<*>> = listOf(
        ModPack::class.java,
        ServerPack::class.java,
        RunConfiguration::class.java,
        ModPackDownload::class.java,
        ServerPackDownload::class.java,
        ErrorEntry::class.java,
        QueueEvent::class.java
    )

    /**
     * Documents a reset must survive: the upload limit's records, so a reset does not hand every address a new hour, and
     * the bans, so it does not pardon an address that uploaded a threat.
     */
    val KEEP: List<Class<*>> = listOf(
        GenerationAdmission::class.java,
        UploadAdmission::class.java,
        UploadBan::class.java
    )
}
