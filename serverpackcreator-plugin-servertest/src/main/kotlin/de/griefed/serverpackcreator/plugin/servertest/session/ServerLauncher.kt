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
package de.griefed.serverpackcreator.plugin.servertest.session

import de.griefed.serverpackcreator.api.plugins.ServerPackCreatorPlugin
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.Logger
import de.griefed.serverpackcreator.plugin.servertest.pack.LaunchablePack
import de.griefed.serverpackcreator.plugin.servertest.pack.ServerPropertiesPatch
import de.griefed.serverpackcreator.plugin.servertest.pack.StartScript
import de.griefed.serverpackcreator.plugin.servertest.pack.StartScriptSelection
import de.griefed.serverpackcreator.plugin.servertest.pack.StartScriptSelector

/**
 * What came of asking to launch a pack.
 *
 * A sealed pair rather than a nullable session, because a refusal carries a reason the user has to read
 * and a success carries a port the user has to connect to — neither is the absence of the other.
 */
sealed interface LaunchOutcome {

    /**
     * The pack is registered and its session built, **but not started** — the caller starts it once its
     * console is on screen, so no output can arrive before there is anywhere to put it.
     */
    data class Started(
        /** The session to start, already registered so a second Start cannot race into the same world. */
        val session: ServerSession,
        /** The port written into the pack's borrowed `server.properties`, and the one to connect to. */
        val port: Int
    ) : LaunchOutcome

    /** Nothing was launched and nothing was taken. [reason] is written for a user, not a log. */
    data class Refused(
        /** Why, in words a dialog can show. */
        val reason: String
    ) : LaunchOutcome
}

/**
 * Everything that has to happen, in order, to get a server pack running — and everything that has to be
 * given back afterwards.
 *
 * Lives in `core` rather than in the tab because none of it is rendering: refusing a pack that is already
 * running, taking a port, taking a *second* port only when RCON is on, borrowing `server.properties`,
 * registering the session before it starts, and releasing all of that exactly once however the run ends.
 * Every branch is therefore reachable headless.
 *
 * @author Griefed
 */
class ServerLauncher(
    /** Hands out ports and takes them back. */
    private val allocator: PortAllocator,
    /** Owns the running sessions, and refuses a second one for the same pack. */
    private val registry: SessionRegistry,
    /** Builds the `server.properties` borrower for a pack. */
    private val patchFor: (File) -> ServerPropertiesPatch = { ServerPropertiesPatch(it) },
    /**
     * Builds the session. Injectable so a guard can hold the close callback this class wired and invoke
     * it, which is the only way to reach the give-back without spawning a real server — the parameters
     * mirror [ServerSession]'s constructor exactly.
     */
    private val sessionFor: (
        workingDirectory: File,
        command: List<String>,
        onLine: (String) -> Unit,
        onState: (SessionState) -> Unit,
        onClosed: () -> Unit
    ) -> ServerSession = { directory, command, onLine, onState, onClosed ->
        ServerSession(directory, command, onLine, onState, onClosed)
    }
) {

    private val log: Logger = LogManager.getLogger(ServerPackCreatorPlugin.PLUGINS_LOGGER_NAME)

    /**
     * Take everything [pack] needs and build its session, or refuse and take nothing.
     *
     * [script] is the one the *user* picked, not one this class chose. A pack that does not carry it is
     * refused with a reason naming the file, which is a better answer than silently running a different one.
     *
     * [onClosed] runs after the plugin's own give-back, so a caller can drop its console without having to
     * know that a port and a borrowed file were released first.
     */
    fun launch(
        pack: LaunchablePack,
        script: StartScript,
        onLine: (String) -> Unit,
        onState: (SessionState) -> Unit,
        onClosed: () -> Unit
    ): LaunchOutcome {
        val selection = StartScriptSelector.selectFor(pack, script)
        if (selection !is StartScriptSelection.Available) {
            return LaunchOutcome.Refused((selection as StartScriptSelection.Missing).reason)
        }

        if (registry.isRunning(pack.directory)) {
            return LaunchOutcome.Refused(
                "${pack.name} is already running. Two servers over one world directory would corrupt it."
            )
        }

        val patch = patchFor(pack.directory)
        val serverPort = allocator.allocate() ?: return LaunchOutcome.Refused(
            "No free port between ${allocator.range.first} and ${allocator.range.last}. Stop a running " +
                    "server, or widen the range in this plugin's config.toml."
        )
        // Only when the pack has RCON switched on: it is a second real listening socket, and two test
        // servers sharing one collide exactly as their game ports would.
        val rconPort = if (patch.rconEnabled()) allocator.allocate() else null

        val givenBack = AtomicBoolean(false)
        // Returns what the user must be told when the borrowed file could not be returned, `null` otherwise.
        val giveBack: () -> String? = {
            // Guarded because it is reachable twice: from the session's close callback, and from the
            // failure path below when the borrow itself fails before any session exists. Releasing twice
            // would hand a live server's port to the next pack.
            if (givenBack.compareAndSet(false, true)) {
                val unrestored = restoreOrExplain(patch)
                allocator.release(serverPort)
                rconPort?.let(allocator::release)
                unrestored
            } else {
                null
            }
        }

        try {
            patch.borrow(serverPort, rconPort)
        } catch (ex: Exception) {
            val unrestored = giveBack()
            return LaunchOutcome.Refused(
                "Could not set the port in ${pack.name}'s ${ServerPropertiesPatch.PROPERTIES_NAME}: ${ex.message}" +
                    unrestored?.let { "\n\n$it" }.orEmpty()
            )
        }

        // A second guard, deliberately not the same one. `giveBack` covers the resources and is shared
        // with the failure path above, where the caller must NOT be told a session closed -- it never got
        // one. This covers the whole close, so a caller is told exactly once even though `ServerSession`
        // already promises that; the promise is one class away and this costs a boolean.
        val closed = AtomicBoolean(false)
        val session = sessionFor(pack.directory, selection.command, onLine, onState) {
            if (closed.compareAndSet(false, true)) {
                giveBack()?.let(onLine)
                registry.unregister(pack.directory)
                onClosed()
            }
        }

        // Registered before it is handed back, so a second Start pressed in the same instant is refused
        // rather than racing into a second server over the same world.
        if (!registry.register(pack.directory, session)) {
            val unrestored = giveBack()
            return LaunchOutcome.Refused(
                "${pack.name} is already running." + unrestored?.let { "\n\n$it" }.orEmpty()
            )
        }

        return LaunchOutcome.Started(session, serverPort)
    }

    /**
     * Return the borrowed `server.properties`, or log at ERROR and return the sentence a user needs to put it
     * back by hand: which file still holds the borrowed port, and where the original is. The backup stays where
     * it is, so the next launch of this pack also restores it before borrowing again.
     */
    private fun restoreOrExplain(patch: ServerPropertiesPatch): String? =
        try {
            patch.restore()
            null
        } catch (ex: Exception) {
            val explanation = "Could not give back ${patch.propertiesFile.absolutePath}: ${ex.message}. It still " +
                    "carries this test's port. Your original is at ${patch.backupFile.absolutePath}; copy it over " +
                    "${patch.propertiesFile.name}, or start this pack here again, which restores it first."
            log.error(explanation, ex)
            explanation
        }
}
