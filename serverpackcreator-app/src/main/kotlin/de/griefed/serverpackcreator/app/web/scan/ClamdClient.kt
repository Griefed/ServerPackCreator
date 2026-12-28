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
package de.griefed.serverpackcreator.app.web.scan

import org.apache.logging.log4j.kotlin.cachedLoggerOf
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.time.Duration
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * clamd's `INSTREAM` command over TCP: `zINSTREAM\0`, the stream in chunks each prefixed by its length as four
 * big-endian bytes, a zero length, then a NUL-terminated reply, and its `STATS` command. A scan is bounded by [timeout]
 * and a `STATS` report by [statsTimeout]: the socket is closed when it runs out, which also ends a write clamd stopped
 * reading.
 */
class ClamdClient(
    private val host: String,
    private val port: Int,
    private val timeout: Duration,
    /** The longest a `STATS` exchange may take, never longer than [timeout]. */
    private val statsTimeout: Duration = STATS_TIMEOUT
) {
    private val log by lazy { cachedLoggerOf(this.javaClass) }

    /** clamd's reply to [input], for example `stream: OK`. */
    fun scan(input: InputStream): ClamdReply = exchange(timeout, "zINSTREAM") { socket, output ->
        val buffer = ByteArray(CHUNK_BYTES)
        var interrupted: IOException? = null
        while (true) {
            // clamd answers at once when a stream exceeds its StreamMaxLength, then closes: stop sending once it has.
            if (socket.getInputStream().available() > 0) {
                break
            }
            val read = input.read(buffer)
            try {
                if (read < 0) {
                    output.writeInt(0)
                    output.flush()
                    break
                }
                output.writeInt(read)
                output.write(buffer, 0, read)
                output.flush()
            } catch (ex: IOException) {
                interrupted = ex
                break
            }
        }
        val reply = if (interrupted == null) {
            readReply(socket)
        } else {
            // A refused stream ends in a broken pipe, with clamd's reason already waiting to be read.
            try {
                readReply(socket)
            } catch (_: IOException) {
                null
            }
        }
        reply ?: throw (interrupted ?: IOException("clamd closed the connection without a reply"))
    }

    /** clamd's `STATS` report, which names its thread pool's maximum on its `THREADS:` line. */
    fun stats(): ClamdReply = exchange(minOf(timeout, statsTimeout), "zSTATS") { socket, output ->
        output.flush()
        readReply(socket) ?: throw IOException("clamd closed the connection without a reply")
    }

    /** Opens a connection, sends [command] and hands both to [conversation], closing the socket once [limit] runs out. */
    private fun <T> exchange(limit: Duration, command: String, conversation: (Socket, DataOutputStream) -> T): T {
        val socket = Socket()
        val deadline = DEADLINES.schedule({ socket.close() }, limit.toMillis(), TimeUnit.MILLISECONDS)
        try {
            socket.soTimeout = limit.toMillis().coerceIn(1, Int.MAX_VALUE.toLong()).toInt()
            socket.connect(
                InetSocketAddress(host, port),
                limit.toMillis().coerceIn(1, CONNECT_TIMEOUT.toMillis()).toInt()
            )
            val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream(), CHUNK_BYTES + Int.SIZE_BYTES))
            output.write("$command\u0000".toByteArray(Charsets.US_ASCII))
            return conversation(socket, output)
        } catch (ex: IOException) {
            if (deadline.isDone) {
                throw SocketTimeoutException("clamd did not finish within $limit").apply { initCause(ex) }
            }
            throw ex
        } finally {
            deadline.cancel(false)
            socket.close()
        }
    }

    /**
     * The reply up to its NUL; `null` when clamd closed without sending anything. A reply cut off before its NUL is the
     * text that arrived, incomplete, and reported as a warning with its length only: the bytes are whatever answered on
     * that port.
     */
    private fun readReply(socket: Socket): ClamdReply? {
        val input = BufferedInputStream(socket.getInputStream())
        val reply = ByteArrayOutputStream()
        while (true) {
            val next = input.read()
            if (next < 0) {
                if (reply.size() == 0) {
                    return null
                }
                log.warn(
                    "clamd at $host:$port ended its reply after ${reply.size()} bytes without the NUL that " +
                            "terminates it. Those bytes are read as the reply, so the scan's outcome follows from them as " +
                            "from any other reply."
                )
                return ClamdReply(reply.toString(Charsets.US_ASCII), complete = false)
            }
            if (next == 0) {
                return ClamdReply(reply.toString(Charsets.US_ASCII), complete = true)
            }
            reply.write(next)
            if (reply.size() > MAX_REPLY_BYTES) {
                throw IOException("clamd's reply has no end")
            }
        }
    }

    /** How the stream is cut up, and the clocks every exchange runs against. */
    companion object {
        /** The most bytes one chunk carries, and so the most the client holds of an upload at once. */
        const val CHUNK_BYTES = 64 * 1024

        /** clamd's replies are a line; anything longer is not one. */
        private const val MAX_REPLY_BYTES = 4096

        /** The longest a connection may take to open, whatever the scan's own timeout. */
        private val CONNECT_TIMEOUT: Duration = Duration.ofSeconds(10)

        /** How long a `STATS` exchange may take by default: it is asked once, on the path that answers an upload. */
        val STATS_TIMEOUT: Duration = Duration.ofSeconds(10)

        /** The maximum on a `STATS` report's `THREADS:` line. */
        private val MAX_THREADS = Regex("""THREADS:[^\n]*\bmax (\d+)""")

        /** clamd's `MaxThreads` as its `STATS` report [stats] names it; `null` when the report names none. */
        fun maxThreadsIn(stats: String): Int? = MAX_THREADS.find(stats)?.groupValues?.get(1)?.toIntOrNull()

        /** Closes the sockets of exchanges that ran out of time; cancelled deadlines leave its queue at once. */
        private val DEADLINES = ScheduledThreadPoolExecutor(1) { task ->
            Thread(task, "clamd-deadline").apply { isDaemon = true }
        }.apply { removeOnCancelPolicy = true }
    }
}

/** clamd's reply to one exchange. */
data class ClamdReply(
    /** The reply up to its NUL, read as US-ASCII. */
    val text: String,
    /** Whether the NUL that ends the reply arrived, rather than the connection closing first. */
    val complete: Boolean
)
