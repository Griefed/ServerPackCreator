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

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/**
 * A clamd on a loopback port, speaking as much of its protocol as [ClamdClient] uses: `zINSTREAM` and `zSTATS`. What it
 * does with an `INSTREAM` is scripted through [behaviour]; what it received is recorded, the stream's bytes counted and
 * discarded so a large stream costs no memory here either.
 */
internal class FakeClamd : AutoCloseable {

    /** What the fake does with an `INSTREAM`. */
    sealed interface Behaviour {
        /** Reads the whole stream, then sends [text] after [delay]. */
        data class Reply(val text: String, val delay: Duration = Duration.ZERO) : Behaviour

        /** Answers as clamd does once more than [maxBytes] arrived, then closes; a shorter stream is clean. */
        data class SizeLimit(val maxBytes: Long) : Behaviour

        /** Reads the whole stream, then sends [text] without the NUL that ends a reply, and closes. */
        data class ReplyWithoutNul(val text: String) : Behaviour

        /** Reads the whole stream, then sends each of [parts] as a write of its own, [pause] apart, and the NUL last. */
        data class SplitReply(val parts: List<String>, val pause: Duration = Duration.ofMillis(100)) : Behaviour

        /** Reads the command and closes without a word. */
        data object CloseWithoutReply : Behaviour

        /** Reads the command and then nothing more, keeping the connection open until the fake is closed. */
        data object StopReading : Behaviour
    }

    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private val closed = CountDownLatch(1)

    /** The port to point a [ClamdClient] at. */
    val port: Int get() = server.localPort

    /** What the next `INSTREAM` gets. */
    @Volatile
    var behaviour: Behaviour = Behaviour.Reply("stream: OK")

    /** What `zSTATS` gets; `null` answers it as an unknown command. */
    @Volatile
    var stats: String? = null

    /** Whether `zSTATS` is read and never answered, keeping the connection open until the fake is closed. */
    @Volatile
    var statsHang = false

    /** Every command received, without its NUL. */
    val commands: MutableList<String> = CopyOnWriteArrayList()

    /** The length of every chunk received, in order. */
    val chunkSizes: MutableList<Int> = CopyOnWriteArrayList()

    /** How many stream bytes arrived. */
    val received = AtomicLong()

    /** How many connections were accepted. */
    val connections = AtomicInteger()

    /** Counted down once the first chunk has arrived. */
    val firstChunk = CountDownLatch(1)

    /** Whether a zero-length chunk ended a stream. */
    @Volatile
    var terminated = false

    init {
        thread(isDaemon = true, name = "fake-clamd") {
            while (!server.isClosed) {
                val socket = try {
                    server.accept()
                } catch (_: IOException) {
                    break // closed by close()
                }
                connections.incrementAndGet()
                thread(isDaemon = true, name = "fake-clamd-connection") { socket.use { serve(it) } }
            }
        }
    }

    private fun serve(socket: Socket) {
        val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
        val output = socket.getOutputStream()
        val command = readUntilNul(input) ?: return
        commands += command
        when (command) {
            "zINSTREAM" -> instream(input, output)
            "zSTATS" ->
                if (statsHang) closed.await()
                else output.answer(stats ?: "UNKNOWN COMMAND")
            else -> output.answer("UNKNOWN COMMAND")
        }
    }

    private fun instream(input: DataInputStream, output: OutputStream) {
        val script = behaviour
        when (script) {
            Behaviour.CloseWithoutReply -> return
            Behaviour.StopReading -> {
                closed.await()
                return
            }
            else -> Unit
        }
        while (true) {
            val length = input.readInt()
            if (length == 0) {
                terminated = true
                break
            }
            chunkSizes += length
            input.skipNBytes(length.toLong())
            val total = received.addAndGet(length.toLong())
            firstChunk.countDown()
            if (script is Behaviour.SizeLimit && total > script.maxBytes) {
                output.answer("INSTREAM size limit exceeded. ERROR")
                return
            }
        }
        when (script) {
            is Behaviour.Reply -> {
                if (!script.delay.isZero) {
                    Thread.sleep(script.delay.toMillis())
                }
                output.answer(script.text)
            }
            is Behaviour.SizeLimit -> output.answer("stream: OK")
            is Behaviour.ReplyWithoutNul -> {
                output.write(script.text.toByteArray(Charsets.US_ASCII))
                output.flush()
            }
            is Behaviour.SplitReply -> {
                for (part in script.parts) {
                    output.write(part.toByteArray(Charsets.US_ASCII))
                    output.flush()
                    Thread.sleep(script.pause.toMillis())
                }
                output.write(0)
                output.flush()
            }
        }
    }

    private fun OutputStream.answer(text: String) {
        write((text + "\u0000").toByteArray(Charsets.US_ASCII))
        flush()
    }

    private fun readUntilNul(input: DataInputStream): String? {
        val buffer = ByteArrayOutputStream()
        while (true) {
            val next = input.read()
            if (next < 0) {
                return null
            }
            if (next == 0) {
                return buffer.toString(Charsets.US_ASCII)
            }
            buffer.write(next)
        }
    }

    override fun close() {
        closed.countDown()
        server.close()
    }

    /** Ports nothing listens on. */
    companion object {
        /** A port that refuses connections: bound once to find a free one, then released. */
        fun refusingPort(): Int = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
    }
}
