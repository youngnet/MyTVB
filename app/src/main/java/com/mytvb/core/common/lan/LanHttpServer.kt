package com.mytvb.core.common.lan

import java.io.InputStream
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** One QR dialog, one capability and one bounded set of connections. */
internal class LanHttpServer(
    private val postPath: String? = null,
    private val bindAddress: java.net.InetAddress? = null,
    private val dispatch: (Socket, LanRequest) -> Unit
) {
    private class Session(val listener: ServerSocket, val token: String) {
        val clients = mutableSetOf<Socket>()
        val workers = ThreadPoolExecutor(4, 4, 0, TimeUnit.MILLISECONDS, ArrayBlockingQueue(4), { job ->
            Thread(job, "lan-client").apply { isDaemon = true }
        })
        val timer = ScheduledThreadPoolExecutor(1) { job ->
            Thread(job, "lan-timeout").apply { isDaemon = true }
        }.apply { removeOnCancelPolicy = true }
    }

    @Volatile private var session: Session? = null
    val port get() = session?.listener?.localPort
    val token get() = session?.token.orEmpty()

    @Synchronized fun start(): Boolean {
        if (session != null) return true
        return try {
            val bytes = ByteArray(16).also(SecureRandom()::nextBytes)
            val capability = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
            val active = Session(ServerSocket(0, 8, bindAddress), capability)
            session = active
            thread(isDaemon = true, name = "lan-accept") {
                try {
                    while (session === active) enqueue(active, active.listener.accept())
                } catch (_: IOException) {
                    // Closing the listener unblocks accept().
                } finally {
                    synchronized(this) { if (session === active) stop() }
                }
            }
            true
        } catch (_: Exception) {
            stop()
            false
        }
    }

    @Synchronized private fun enqueue(active: Session, client: Socket) {
        if (active !== session || active.clients.size >= 8) {
            runCatching { client.close() }
            return
        }
        active.clients.add(client)
        // Total deadline includes queueing and slow trickle reads. Also bound blocked downloads.
        val deadline = active.timer.schedule({ runCatching { client.close() } }, 10, TimeUnit.SECONDS)
        try {
            active.workers.execute {
                try {
                    client.use {
                        val request = try {
                            LanRequest.read(it.getInputStream(), active.token, postPath)
                        } catch (bad: LanRequest.Invalid) {
                            it.getOutputStream().write(("HTTP/1.1 ${bad.status} Error\r\n" +
                                "Content-Length: 0\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n")
                                .toByteArray(Charsets.US_ASCII))
                            return@use
                        }
                        if (session === active && !it.isClosed) dispatch(it, request)
                    }
                } catch (_: Exception) {
                    // A disconnected peer cannot affect the next request. Never log the request URL.
                } finally {
                    deadline.cancel(false)
                    synchronized(this) { active.clients.remove(client) }
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            deadline.cancel(false)
            active.clients.remove(client)
            runCatching { client.close() }
        }
    }

    /** Serialize the actual mutation with stop(), never the socket reads. */
    @Synchronized fun ifActive(socket: Socket, save: () -> Unit) {
        if (!socket.isClosed && session?.clients?.contains(socket) == true) save()
    }

    @Synchronized fun stop() {
        val active = session ?: return
        session = null
        runCatching { active.listener.close() }
        active.clients.forEach { runCatching { it.close() } }
        active.clients.clear()
        active.workers.shutdownNow()
        active.timer.shutdownNow()
    }
}

internal data class LanRequest(
    val method: String, val path: String, val query: Map<String, String>, val body: String
) {
    class Invalid(val status: Int = 400) : IOException()

    companion object {
        private const val MAX_BODY_BYTES = 16 * 1024

        fun read(input: InputStream, token: String, postPath: String?): LanRequest {
            // Read only through the request line before authorizing. No unbounded readLine().
            fun line(source: InputStream, limit: Int): String {
                val result = StringBuilder()
                while (result.length <= limit) {
                    when (val b = source.read()) {
                        -1, 10 -> throw Invalid()
                        13 -> {
                            if (source.read() != 10) throw Invalid()
                            return result.toString()
                        }
                        else -> if (b < 32 && b != 9) throw Invalid() else result.append(b.toChar())
                    }
                }
                throw Invalid(431)
            }
            val request = line(input, 2048).split(' ')
            if (request.size != 3 || request[2] !in setOf("HTTP/1.0", "HTTP/1.1")) throw Invalid()
            val method = request[0]
            val path = request[1].substringBefore('?')
            if (method != "GET" && !(method == "POST" && path == postPath)) throw Invalid(405)
            val query = mutableMapOf<String, String>()
            try {
                for (pair in request[1].substringAfter('?', "").split('&')) {
                    if (pair.isEmpty()) continue
                    val key = URLDecoder.decode(pair.substringBefore('='), "UTF-8")
                    val value = URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8")
                    if (query.put(key, value) != null) throw Invalid()
                }
            } catch (_: IllegalArgumentException) {
                throw Invalid()
            }
            if (path != "/" && path != "/index.html" && (token.isEmpty() || query["t"] != token)) throw Invalid(403)

            val buffered = input.buffered()
            var remaining = 8192
            var length: Int? = null
            while (true) {
                val header = line(buffered, remaining - 2)
                remaining -= header.length + 2
                if (header.isEmpty()) break
                val key = header.substringBefore(':')
                if (':' !in header || key.isEmpty() || key.any { it <= ' ' }) throw Invalid()
                when {
                    key.equals("Transfer-Encoding", true) -> throw Invalid()
                    key.equals("Content-Length", true) -> {
                        val raw = header.substringAfter(':').trim()
                        if (length != null || raw.any { it !in '0'..'9' }) throw Invalid()
                        length = raw.toIntOrNull() ?: throw Invalid()
                        if (length > MAX_BODY_BYTES) throw Invalid(413)
                    }
                }
            }
            if (method == "GET") {
                if ((length ?: 0) != 0) throw Invalid()
                return LanRequest(method, path, query, "")
            }
            val payload = ByteArray(length?.takeIf { it > 0 } ?: throw Invalid())
            var offset = 0
            while (offset < payload.size) {
                val n = buffered.read(payload, offset, payload.size - offset)
                if (n < 1) throw Invalid()
                offset += n
            }
            return LanRequest(method, path, query, payload.decodeToString(throwOnInvalidSequence = true))
        }
    }
}
