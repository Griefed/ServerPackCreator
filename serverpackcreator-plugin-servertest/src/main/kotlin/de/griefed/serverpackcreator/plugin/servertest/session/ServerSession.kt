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
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.Logger
import java.io.File
import java.io.IOException
import java.io.Writer
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import de.griefed.serverpackcreator.plugin.servertest.pack.StartScriptSelector

/**
 * One launched server pack: the process, its console, and the line into its standard input.
 *
 * Launches through the pack's **own start script** rather than a hand-built `java` command. That is the whole
 * point of the feature: the scripts install the modloader, choose a Java version, handle the ServerStarterJar
 * and clean up after a version change, so a test that bypassed them would not be testing what ships.
 *
 * **Standard input stays open**, which is the one thing every other runner in this repository gets wrong for
 * this purpose. `start.sh` blocks on `read` three times — a spaces-in-path confirmation, Mojang's EULA, and a
 * "press any key" on exit — and the Minecraft server reads its own commands from stdin afterwards. One pipe
 * serves all of it: the user types `I agree` to get past the EULA and `stop` to shut the server down. The
 * plugin deliberately writes no `eula.txt` of its own; accepting a licence is the user's to do, and letting
 * the script ask is what exercises that branch.
 *
 * Knows nothing about Swing. Callbacks arrive on the reader thread, so a GUI caller marshals them to the
 * event dispatch thread itself — which is also what lets this be tested headless against a real script.
 *
 * @author Griefed
 */
class ServerSession(
    /** The server pack; the script is run with this as its working directory. */
    private val workingDirectory: File,
    /** The argv to spawn, from [StartScriptSelector]. */
    private val command: List<String>,
    /** Called for every console line as it arrives, on the reader thread. */
    private val onLine: (String) -> Unit,
    /** Called on every state transition, on the reader thread. */
    private val onState: (SessionState) -> Unit,
    /**
     * Called exactly once after the process is gone, for giving back the port and the borrowed
     * `server.properties`. Runs however the session ended, including a crash.
     */
    private val onClosed: () -> Unit
) {

    /** The spawned script, or `null` before [start]. */
    private var process: Process? = null

    /** The pipe into the script's standard input, held open for the life of the session. */
    private var standardInput: Writer? = null

    /** Guards [onClosed] so a session that is stopped, killed and then exits still gives its port back once. */
    private val closed = AtomicBoolean(false)

    /** Set by the first line the listener failed to take, so that failure is logged once. */
    private val listenerFailed = AtomicBoolean(false)

    private val log: Logger = LogManager.getLogger(ServerPackCreatorPlugin.PLUGINS_LOGGER_NAME)

    /** The current state, also pushed to [onState] on every change. */
    @Volatile
    var state: SessionState = SessionState.Starting
        private set

    /**
     * Spawn the start script and begin streaming its console.
     *
     * stderr is merged into stdout so the console shows the same interleaving a terminal would.
     */
    fun start() {
        val spawned = try {
            ProcessBuilder(command)
                .directory(workingDirectory)
                .redirectErrorStream(true)
                .start()
        } catch (ex: IOException) {
            // Never thrown at the caller: start() is wired to a button, and the console is where a user
            // looks for why nothing happened. A missing bash or an unexecutable script arrives here.
            emit("Could not launch ${command.joinToString(" ")} in ${workingDirectory.absolutePath}: ${ex.message}")
            transitionTo(SessionState.Exited(null))
            close()
            return
        }

        process = spawned
        standardInput = spawned.outputStream.bufferedWriter()
        transitionTo(SessionState.Starting)

        Thread({ pump(spawned) }, "servertest-console-${workingDirectory.name}")
            .apply { isDaemon = true }
            .start()
    }

    /**
     * Read the merged console until end of stream, then reap the process.
     *
     * The ready-line is only looked for while [SessionState.Starting]: after boot the same text can arrive
     * from chat or from a mod echoing the log, and re-entering Ready from Stopping would tell the user a
     * shutting-down server is available.
     */
    private fun pump(spawned: Process) {
        try {
            spawned.inputStream.bufferedReader().forEachLine { line ->
                emit(line)
                if (state == SessionState.Starting && READY_LINE.containsMatchIn(line)) {
                    transitionTo(SessionState.Ready)
                }
            }
        } catch (ex: IOException) {
            emit("Console stream ended unexpectedly: ${ex.message}")
        }

        val exitCode = runCatching { spawned.waitFor() }.getOrNull()
        runCatching { standardInput?.close() }
        transitionTo(SessionState.Exited(exitCode))
        close()
    }

    /**
     * Write [line] to the script's standard input, terminated, and flush.
     *
     * Returns whether it was delivered: a session whose process has gone cannot take input, and the console
     * pane says so rather than silently swallowing what the user typed.
     */
    fun send(line: String): Boolean {
        val writer = standardInput ?: return false
        if (process?.isAlive != true) {
            return false
        }
        return try {
            synchronized(writer) {
                writer.write(line)
                writer.write("\n")
                writer.flush()
            }
            true
        } catch (ex: IOException) {
            // The process exited between the liveness check and the write. Not exceptional, and not worth a
            // console line the user did not cause -- the refusal is the answer.
            false
        }
    }

    /**
     * Ask the server to shut down the way a console operator would, by typing `stop`.
     *
     * This is the *graceful* path and the reason standard input is open at all — the server saves its world
     * and exits on its own. [kill] is the fallback for a server that will not.
     */
    fun stop(): Boolean {
        if (process?.isAlive != true) {
            return false
        }
        transitionTo(SessionState.Stopping)
        return send(STOP_COMMAND)
    }

    /** Kill the script and everything it started, immediately. For a server that will not stop on its own. */
    fun kill() {
        val spawned = process ?: return
        if (!spawned.isAlive) {
            return
        }
        transitionTo(SessionState.Stopping)

        // Descendants are collected BEFORE anything is killed: once the shell dies its children are
        // reparented and stop being its descendants, so collecting afterwards finds nothing. `start.sh` is a
        // launcher and the server is its child, so killing the shell alone would leave the server holding
        // the world directory, the port and its heap.
        val descendants = spawned.toHandle().descendants().toList()
        descendants.forEach { it.destroy() }
        spawned.destroy()

        // Polled rather than `onExit().get(...)`: that future NEVER completes for a descendant nobody
        // will reap, so under a container PID 1 that is not an init the old loop spent the entire shared
        // budget waiting on processes that had already exited. `-clientside` measured the same change at
        // 5000+ ms -> 3 ms on a process that had already stopped.
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(GRACEFUL_TEARDOWN_SECONDS)
        while (descendants.any { isStillRunning(it) } && System.nanoTime() < deadline) {
            Thread.sleep(TEARDOWN_POLL_MILLIS)
        }

        if (spawned.isAlive) {
            spawned.destroyForcibly()
        }
        descendants.filter { isStillRunning(it) }.forEach { it.destroyForcibly() }
    }

    /**
     * Record and publish a state change, unless the session has already ended.
     *
     * [SessionState.Exited] is terminal. Without this, a `stop()` that checks liveness and then transitions
     * can be overtaken by the process actually exiting, and the late `Stopping` overwrites `Exited` — which
     * leaves the pack's row reading "Stopping…" for good, for a server that is long gone.
     */
    @Synchronized
    private fun transitionTo(next: SessionState) {
        if (state is SessionState.Exited) {
            return
        }
        state = next
        onState(next)
    }

    /**
     * Hand a console line to the listener without letting a throwing listener kill the reader thread. The first
     * failure is logged; later ones are not, so a broken listener cannot flood the log once per line.
     */
    private fun emit(line: String) {
        try {
            onLine(line)
        } catch (ex: Exception) {
            if (listenerFailed.compareAndSet(false, true)) {
                log.warn(
                    "The console of ${workingDirectory.absolutePath} failed to show a line; " +
                        "later lines may be missing too.",
                    ex
                )
            }
        }
    }

    /** Run [onClosed] the first time only, whatever path the session ended by. */
    private fun close() {
        if (closed.compareAndSet(false, true)) {
            try {
                onClosed()
            } catch (ex: Exception) {
                log.warn(
                    "Closing the session for ${workingDirectory.absolutePath} failed; its port or server.properties " +
                        "may not have been given back.",
                    ex
                )
            }
        }
    }

    /** Console text this session recognises, shared verbatim with the runners that watch for the same lines. */
    companion object {
        /**
         * The vanilla server's ready-line, and the point at which a client can connect.
         *
         * Same spelling as `HostProcessServerRunner` and `ContainerServerRunner` use, because it is the same
         * fact about the same servers; a plugin cannot reach either of those modules to share the constant.
         */
        val READY_LINE = Regex("""Done \([^)]*\)! For help""")

        /** How long the process tree gets to exit on SIGTERM before it is forced. */
        const val GRACEFUL_TEARDOWN_SECONDS = 5L

        /** How often the descendants are re-checked while they are given their chance to exit on SIGTERM. */
        const val TEARDOWN_POLL_MILLIS = 25L

        /** What a console operator types to shut a Minecraft server down cleanly, world saved. */
        const val STOP_COMMAND = "stop"

        /**
         * Whether [handle] names a process teardown must still deal with — one that is *running*, not
         * merely one whose PID is still in the table.
         *
         * `isAlive` answers the second question: it stays true for a process that has exited and not yet
         * been reaped, and an orphan reparented to a PID 1 that is not an init is never reaped at all.
         * Such a process holds no port, no world directory and no heap, so waiting on it or force-killing
         * it achieves nothing. The command line is what separates the two states — the kernel drops it on
         * exit while the PID lingers — and it is readable here because every handle teardown sees belongs
         * to a process this JVM started, under the same user.
         */
        internal fun isStillRunning(handle: ProcessHandle): Boolean =
            handle.isAlive && handle.info().command().isPresent
    }
}
