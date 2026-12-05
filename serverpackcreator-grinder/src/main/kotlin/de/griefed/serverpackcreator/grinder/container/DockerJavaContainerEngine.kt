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
package de.griefed.serverpackcreator.grinder.container

import com.github.dockerjava.api.DockerClient
import com.github.dockerjava.api.async.ResultCallback
import com.github.dockerjava.api.model.*
import com.github.dockerjava.core.DefaultDockerClientConfig
import com.github.dockerjava.core.DockerClientImpl
import com.github.dockerjava.zerodep.ZerodepDockerHttpClient
import de.griefed.serverpackcreator.api.utilities.common.orNullLogged
import de.griefed.serverpackcreator.clientside.boot.BootDeadline
import de.griefed.serverpackcreator.clientside.boot.SuspendAwareDeadline
import org.apache.logging.log4j.kotlin.cachedLoggerOf
import java.time.Duration
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The production [ContainerEngine]: drives the Docker Engine API (via docker-java + the zerodep
 * transport) to create a hardened container from a [ContainerSpec], stream its console while watching
 * for the ready-line, stop it once ready or timed out, read its exit code, and force-remove it.
 *
 * Its behaviour against a real daemon needs a live one, which is why the orchestration that *can* be tested
 * lives in [ContainerServerRunner] behind the [ContainerEngine] seam; only how it treats a daemon that does not
 * answer is unit-tested, against a scripted docker-java client. This class is the thin, imperative docker-java
 * translation only.
 *
 * @author Griefed
 */
class DockerJavaContainerEngine(
    /** The docker-java client; defaults to one built from the ambient Docker environment. */
    private val client: DockerClient = defaultClient(),
    /**
     * How long a container gets to exit on its own during [close] before it is killed. A parameter so a test
     * can shorten it; production always takes [SHUTDOWN_GRACE].
     */
    private val shutdownGrace: Duration = SHUTDOWN_GRACE,
    /**
     * How many consecutive liveness polls the daemon may leave unanswered before a boot is abandoned. A parameter
     * so a test can shorten it; production always takes [MAX_UNANSWERED_POLLS].
     */
    private val maxUnansweredPolls: Int = MAX_UNANSWERED_POLLS
) : ContainerEngine {
    private val log by lazy { cachedLoggerOf(this.javaClass) }

    /**
     * Identifies this engine among any others sharing the daemon, and every container it creates carries it.
     *
     * Random per instance rather than derived from the process: a pid means nothing to a second grinder in
     * its own pid namespace, which is precisely the case on a CI runner, and two engines in one JVM would
     * share it anyway.
     */
    val instanceId: String = UUID.randomUUID().toString()

    /**
     * Containers currently owned by this engine. [run]'s `finally` removes a container on the normal
     * path, but that block never executes if the JVM is torn down mid-boot — which is exactly what a
     * `SIGTERM` to the daemon does — leaking a running Minecraft server. [close] force-removes whatever
     * is still tracked, so shutdown cleans up after in-flight work.
     */
    private val liveContainers: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())

    /**
     * Set by [close] before it sweeps, so a container cannot be created behind it.
     *
     * `GrindPool.requestStop` only stops a worker taking a *new candidate*, and once shutdown hooks are running
     * the JVM no longer waits for worker threads — so a worker between its loader install and its mod boot could
     * start a container after the sweep and have it outlive the process.
     */
    private val closed = AtomicBoolean(false)

    override fun run(spec: ContainerSpec, readyPattern: Regex, timeout: Duration, onLine: (String) -> Unit): ContainerRunOutput {
        check(!closed.get()) { "The container engine is shutting down; refusing to start a new container." }
        val containerId = client.createContainerCmd(spec.image)
            .withHostConfig(hostConfigFor(spec))
            .withCmd(spec.command)
            .withWorkingDir(spec.workingDir)
            .withUser(spec.user)
            // Fixed rather than the daemon's default (the container id), because `hostConfigFor` has to map it
            // to an address and the id does not exist until after this call. See CONTAINER_HOST_NAME.
            .withHostName(spec.hostName)
            // Stamped so a container that outlives its JVM can still be identified. Nothing else can find it:
            // it has no name, no autoremove, and the tracking set above dies with the process. Two labels,
            // because "a grinder made this" and "*this* engine made this" are different questions and only
            // the second one can be asked safely while something else shares the daemon.
            .withLabels(mapOf(OWNER_LABEL to "1", INSTANCE_LABEL to instanceId))
            .exec()
            .id
        liveContainers.add(containerId)
        // Re-checked after the add, not only before the create: close() may have swept in between, and then
        // this container is in nobody's list. Either close() sees it here, or this sees close().
        if (closed.get()) {
            val _ = runCatching { client.removeContainerCmd(containerId).withForce(true).exec() }
            liveContainers.remove(containerId)
            throw IllegalStateException("The container engine shut down while this container was being created.")
        }

        val lines = Collections.synchronizedList(ArrayList<String>())
        val ready = AtomicBoolean(false)
        try {
            client.startContainerCmd(containerId).exec()
            val logStream = client.logContainerCmd(containerId)
                .withStdOut(true)
                .withStdErr(true)
                .withFollowStream(true)
                .withTailAll()
                .exec(object : ResultCallback.Adapter<Frame>() {
                    override fun onNext(frame: Frame) {
                        for (line in String(frame.payload, Charsets.UTF_8).split("\n")) {
                            if (line.isEmpty()) continue
                            lines.add(line)
                            // Hand the line on at once; a throwing sink must never break the boot stream.
                            val _ = runCatching { onLine(line) }
                            if (readyPattern.containsMatchIn(line)) {
                                ready.set(true)
                            }
                        }
                    }
                })

            // The budget must not be spent while the host is asleep. A suspend freezes the container mid-boot, and a
            // wall-clock deadline then expires on a server that never got the time — measured on a laptop
            // idle-sleeping in ~16-minute cycles, 19 of 153 verdicts read `timed out`, several of them
            // `SURVIVED (timed out)` whose console showed the server reaching ready seconds after launch. Each
            // suspended interval is added back to the deadline, so the timeout means "the boot had this long and did
            // not make it" rather than "this much clock passed".
            val deadline = SuspendAwareDeadline(timeout, POLL_INTERVAL_MILLIS) { gapMillis ->
                log.warn(
                    "The host appears to have suspended for ~${gapMillis / 1000}s while booting; that time is not counted " +
                        "against the boot's ${timeout.toMinutes()}-minute budget. Keep the machine awake for a sweep " +
                        "(e.g. `caffeinate -ims`) — a boot interrupted this way learns nothing either way."
                )
            }
            // The loop's own last answer, reused rather than asked again: the daemon is round-tripped once
            // per poll as it is, and a second inspect here would be a different moment in time.
            val liveness = LivenessPolls(containerId)
            var stillRunning = liveness.stillRunning()
            while (stillRunning && !ready.get() && deadline.hasTimeLeft()) {
                Thread.sleep(POLL_INTERVAL_MILLIS)
                deadline.tick()
                stillRunning = liveness.stillRunning()
            }
            val timedOut = BootDeadline.timedOut(ready = ready.get(), stillRunning = stillRunning)

            // A server that became ready stays up by design, so stop it; classification keys on the
            // captured lines + exit code, never on liveness. Kill if a graceful stop fails. A container the
            // daemon will not describe is stopped too: stopping an exited one is harmless, leaving a live one is not.
            if (isRunning(containerId).getOrDefault(true)) {
                runCatching { client.stopContainerCmd(containerId).withTimeout(10).exec() }
                    .onFailure { val _ = runCatching { client.killContainerCmd(containerId).exec() } }
            }
            val _ = runCatching { logStream.close() }

            return ContainerRunOutput(ArrayList(lines), exitCodeOf(containerId), timedOut)
        } finally {
            runCatching { client.removeContainerCmd(containerId).withForce(true).exec() }
                .onFailure { failure ->
                    // On shutdown `close()` has already removed it, so this is the expected 404 rather than a
                    // problem -- and a WARN here is indistinguishable in the journal from a removal that really
                    // did fail, which is exactly the noise that makes a real one hard to spot.
                    if (closed.get()) {
                        log.debug("Container $containerId was already removed by the shutdown sweep.")
                    } else {
                        log.warn("Could not remove container $containerId: ${failure.message}")
                    }
                }
            liveContainers.remove(containerId)
        }
    }

    /**
     * Force-remove every container this engine still owns. Called on shutdown so a boot interrupted by a
     * `SIGTERM` cannot leave a Minecraft server running — [run]'s `finally` is skipped when the JVM dies
     * mid-boot. Safe to call repeatedly and never throws: a container that already vanished is fine.
     */
    override fun close() {
        closed.set(true)
        val abandoned = liveContainers.toList()
        if (abandoned.isEmpty()) {
            return
        }
        log.info(
            "Stopping ${abandoned.size} container(s) abandoned by an interrupted run — " +
                "${shutdownGrace.seconds}s to exit on their own, then killed."
        )
        // Concurrently, because the grace window is per container: ten workers stopped one after another would
        // be ten times the window, and would blow through the unit's TimeoutStopSec into the SIGKILL this whole
        // path exists to avoid.
        val stoppers = Executors.newFixedThreadPool(minOf(abandoned.size, MAX_PARALLEL_STOPS))
        try {
            val pending = abandoned.map { containerId -> stoppers.submit { stopThenRemove(containerId) } }
            if (!awaitWithin(pending, shutdownGrace)) {
                log.warn(
                    "Some containers did not stop within ${shutdownGrace.seconds}s; abandoning them so shutdown can " +
                        "finish. They carry the $OWNER_LABEL label and are reaped on the next start."
                )
            }
        } finally {
            stoppers.shutdownNow()
        }
    }

    /**
     * Ask one container to exit, then remove it. `docker stop` with a timeout is SIGTERM to PID 1 followed by
     * the daemon's own SIGKILL once [shutdownGrace] passes, where `remove --force` is that SIGKILL with no
     * warning at all.
     *
     * **Sending the signal is this engine's half of the contract; honouring it is the container's.** The kernel
     * discards a default-action signal aimed at PID 1, so a container whose PID 1 installs no handler cannot
     * act on it and is killed when the window expires — which is what a boot's `bash start.sh` does. The
     * landmine in this package's `CLAUDE.md` has the measurement and what it costs.
     */
    private fun stopThenRemove(containerId: String) {
        runCatching { client.stopContainerCmd(containerId).withTimeout(shutdownGrace.seconds.toInt()).exec() }
            .onFailure { log.debug("Container $containerId did not stop cleanly: ${it.message}") }
        runCatching { client.removeContainerCmd(containerId).withForce(true).exec() }
            .onFailure { log.warn("Could not remove abandoned container $containerId: ${it.message}") }
        liveContainers.remove(containerId)
    }

    /**
     * Remove every container carrying [OWNER_LABEL] that this engine did not create, which at startup can
     * only be an orphan of a previous process — this engine has started none yet.
     *
     * **LANDMINE: this still assumes one grinder per Docker daemon, and a label cannot fix that.** Skipping
     * its own containers is the part that *is* fixable and is done here; what remains is that a container
     * belonging to a **second, live** engine is indistinguishable from one left by a process that died,
     * because the daemon knows only what made a container, never whether that maker is still running. A pid
     * would not settle it either: the other grinder is in its own pid namespace — on a CI runner, in its own
     * job container — so its pid either does not exist here or belongs to something else entirely.
     *
     * So two grinders sharing a daemon must still be kept apart by whoever starts them. The shipped unit is
     * a singleton service, and `.forgejo/workflows/test.yml` serialises the job that runs the container
     * suite for the same reason.
     */
    override fun reapOrphans(): Int {
        val labelled = runCatching {
            client.listContainersCmd().withShowAll(true)
                .withLabelFilter(mapOf(OWNER_LABEL to "1"))
                .exec()
        }.getOrElse {
            log.warn("Could not list containers to reap orphans: ${it.message}")
            return 0
        }
        // Never the reaper's own. At startup there are none, but this is public and nothing stops a running
        // engine calling it — and "orphan" has always meant "not mine", so say it rather than rely on when
        // it happens to be called.
        val orphans = labelled.filter { it.labels?.get(INSTANCE_LABEL) != instanceId }
        if (orphans.isEmpty()) {
            return 0
        }
        log.info("Reaping ${orphans.size} container(s) left behind by a previous run — a kill, not a clean stop.")
        return orphans.count { orphan ->
            runCatching { client.removeContainerCmd(orphan.id).withForce(true).exec() }
                .onFailure { log.warn("Could not reap orphaned container ${orphan.id}: ${it.message}") }
                .isSuccess
        }
    }

    /**
     * Ask the daemon whether [image] is there, treating *any* failure to answer as "no".
     *
     * A missing image and an unreachable daemon are different causes with one consequence — nothing can be
     * booted — so both return `false` and the reason is logged rather than folded into the return type. Only
     * a `docker pull`/`docker build` or a running daemon fixes either, and the preflight's message names both.
     */
    override fun hasImage(image: String): Boolean =
        runCatching { client.inspectImageCmd(image).exec() }
            .onFailure { log.warn("Could not confirm the runtime image '$image' with the container daemon: ${it.message}", it) }
            .isSuccess

    /** Translate the platform-agnostic [spec] into a docker-java [HostConfig] with the hardening on. */
    private fun hostConfigFor(spec: ContainerSpec): HostConfig {
        val hostConfig = HostConfig.newHostConfig()
            .withNetworkMode(spec.networkMode)
            .withMemory(spec.resources.memoryBytes)
            // Both halves, always: a quota is a fraction of a period, so sending one without the other leaves
            // the cap at whatever the daemon's default period makes it. Measured with the period dropped, a
            // requested 1.5 cores arrived in the kernel as 75000/100000 -- 0.75 cores, silently.
            .withCpuQuota(spec.resources.cpuQuota)
            .withCpuPeriod(spec.resources.cpuPeriod)
            .withPidsLimit(spec.resources.pidsLimit)
            .withReadonlyRootfs(spec.readonlyRootfs)
            .withBinds(spec.mounts.map { Bind(it.hostPath, Volume(it.containerPath), if (it.readOnly) AccessMode.ro else AccessMode.rw) })
            // The name resolution the daemon gives a *networked* container: it writes `<ip> <hostname>` into
            // /etc/hosts, which is what makes a container's own name resolvable. A `none`-network boot has no
            // address to write, so the entry is added by hand and pointed at loopback -- the mod must stay
            // unable to reach anything, but it must be able to look *itself* up. Verified against docker 29.7.2
            // that an extra host is written even with no network; without it `getaddrinfo` fails and every boot
            // opens with three `UnknownHostException` stacktraces from log4j's getLocalHost().
            .withExtraHosts("${spec.hostName}:$LOOPBACK_ADDRESS")
        if (spec.dropAllCapabilities) {
            hostConfig.withCapDrop(Capability.ALL)
        }
        if (spec.noNewPrivileges) {
            hostConfig.withSecurityOpts(listOf("no-new-privileges"))
        }
        if (spec.tmpfsMounts.isNotEmpty()) {
            // Executable on purpose -- an untrusted mod may need to map a native library it unpacked here.
            // See TMPFS_OPTIONS for the measurement and the trade-off it records.
            hostConfig.withTmpFs(spec.tmpfsMounts.associateWith { TMPFS_OPTIONS })
        }
        return hostConfig
    }

    /** Whether the container is currently running, or -- logged at WARN -- the daemon's failure to say. */
    private fun isRunning(containerId: String): Result<Boolean> =
        try {
            Result.success(client.inspectContainerCmd(containerId).exec().state.running == true)
        } catch (ex: Exception) {
            if (ex is InterruptedException) {
                Thread.currentThread().interrupt()
                throw ex
            }
            log.warn("The Docker daemon did not say whether container $containerId is still running", ex)
            Result.failure(ex)
        }

    /**
     * One boot's liveness polls. An unanswered poll counts as still running, because reading it as stopped would
     * end the wait and remove a container that is still booting, then classify its console as though it had
     * finished. Only [maxUnansweredPolls] unanswered in a row abandon the boot, by throwing: the row then reads
     * `ERROR` with the daemon named as the reason, never a verdict about the mod drawn from a console cut short.
     */
    private inner class LivenessPolls(private val containerId: String) {
        private var unanswered = 0

        /** This poll's answer; throws [IllegalStateException] once the daemon has been silent too long. */
        fun stillRunning(): Boolean = isRunning(containerId).fold(
            onSuccess = { running ->
                unanswered = 0
                running
            },
            onFailure = { failure ->
                unanswered++
                if (unanswered >= maxUnansweredPolls) {
                    val reason = "The Docker daemon left $unanswered consecutive liveness polls of container " +
                        "$containerId unanswered, so the boot was abandoned: ${failure.message}"
                    log.error(reason, failure)
                    throw IllegalStateException(reason, failure)
                }
                true
            }
        )
    }

    /**
     * The container's exit code, or `null` when the daemon reports none or cannot be asked. A `null` reads as
     * INCONCLUSIVE in `BootLogClassifier` even for a boot that exited non-zero, so a failed inspect is logged
     * with its cause rather than passed off as a boot that ended without one.
     */
    internal fun exitCodeOf(containerId: String): Int? =
        orNullLogged(
            log.delegate,
            "Could not read the exit code of container $containerId; the boot is classified without one"
        ) { client.inspectContainerCmd(containerId).exec().state.exitCodeLong?.toInt() }

    /** The poll interval, the ownership labels, the bounded shutdown wait and the Docker client factory. */
    companion object {
        /** How often the boot's liveness and ready-state are polled. */
        internal const val POLL_INTERVAL_MILLIS = 500L

        /**
         * Consecutive unanswered liveness polls after which a boot is abandoned: 60 at [POLL_INTERVAL_MILLIS], i.e.
         * at least half a minute of silence. Long enough to ride out a stalled socket or a daemon restart under
         * `live-restore` (which keeps containers running), short against a boot budget of minutes. Counted in
         * polls rather than wall time, so a host suspend cannot spend it; the boot budget still bounds the wait.
         */
        internal const val MAX_UNANSWERED_POLLS = 60

        /**
         * The address a container's own hostname is mapped to. Loopback, because a network-less container has
         * no other one — and the point is only that the name resolves, never that anything is reachable.
         */
        private const val LOOPBACK_ADDRESS = "127.0.0.1"

        /**
         * Docker label every container this engine creates carries, so one that outlives its JVM can still be
         * found. Without it an orphan is indistinguishable from any other container on the host.
         */
        const val OWNER_LABEL = "de.griefed.serverpackcreator.grinder"

        /**
         * Docker label carrying *which* engine created a container, where [OWNER_LABEL] says only that a
         * grinder did.
         *
         * The difference is the whole of this label's reason to exist: every question asked of the daemon
         * through the owner label alone — what is still running, what may be removed — is a question about
         * the entire machine, and is only safe while one grinder has that machine to itself.
         */
        const val INSTANCE_LABEL = "de.griefed.serverpackcreator.grinder.instance"



        /**
         * Wait for [pending] to finish, but never longer than [budget] **in total**, reporting whether they all
         * did.
         *
         * One budget across the whole set rather than one per task, which is the distinction that matters: a
         * per-task timeout multiplied by the number of abandoned containers is how a bounded wait becomes an
         * unbounded one again. A task still running when the budget is spent is simply left — the caller's
         * `shutdownNow` interrupts it, its container keeps the owner label, and the next start reaps it. That is
         * strictly better than holding the shutdown hook open until systemd SIGKILLs the process, because a
         * SIGKILL orphans containers with nothing left to collect them.
         *
         * A failing task counts as finished: the drain cares whether it is still *waiting*, and the failure has
         * already been logged where it happened.
         */
        internal fun awaitWithin(pending: List<Future<*>>, budget: Duration): Boolean {
            val deadline = System.nanoTime() + budget.toNanos()
            for (task in pending) {
                val remaining = deadline - System.nanoTime()
                if (remaining <= 0) {
                    return pending.all { it.isDone }
                }
                // A throwing task is done, not pending, so only a timeout ends the wait early.
                runCatching { task.get(remaining, TimeUnit.NANOSECONDS) }
                    .onFailure { if (it is TimeoutException) return pending.all { finished -> finished.isDone } }
            }
            return true
        }

        /** Build a [DockerClient] from the ambient Docker environment (DOCKER_HOST, TLS settings, …). */
        fun defaultClient(): DockerClient {
            val config = DefaultDockerClientConfig.createDefaultConfigBuilder().build()
            val httpClient = ZerodepDockerHttpClient.Builder()
                .dockerHost(config.dockerHost)
                .sslConfig(config.sslConfig)
                .build()
            return DockerClientImpl.getInstance(config, httpClient)
        }
    }
}
