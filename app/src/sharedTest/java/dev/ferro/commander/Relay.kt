package dev.ferro.commander

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/** Counts connections and bytes on their way from the servers. Also slows them down and cuts them. */
internal class Relay(private val ports: Map<Int, Int>) : AutoCloseable {
    /** For servers on 127.0.0.1 at the same ports. */
    constructor(vararg ports: Int) : this(ports.associateWith { it })

    /** Another loopback address, because FTP names the ports for its data. */
    val host = "127.0.0.2"
    val received = AtomicLong()
    val requests = AtomicInteger()
    val connections = AtomicInteger()
    @Volatile var roundTripMillis = 0L
    /** Connections stay, but nothing gets through any more, as when a server loses its power. */
    @Volatile var silent = false
    /** Nobody gets through to the servers, as without a network. Use it together with [cut]. */
    @Volatile var away = false
    private val sockets = CopyOnWriteArrayList<Socket>()
    private val listeners = ports.keys.map { ServerSocket(it, 50, InetAddress.getByName(host)) }
    private val threads = listeners.map { listener ->
        thread(isDaemon = true) {
            while (true) {
                val near = try { listener.accept() } catch (_: Exception) { break }
                if (away) { near.close(); continue }
                val far = try { Socket("127.0.0.1", ports.getValue(listener.localPort)) } catch (_: Exception) { near.close(); continue }
                connections.incrementAndGet()
                for (socket in listOf(near, far)) {
                    socket.tcpNoDelay = true
                    sockets += socket
                }
                pass(near, far) { requests.incrementAndGet() }
                pass(far, near) { received.addAndGet(it.toLong()) }
            }
        }
    }

    /** One thread receives and one sends, so that data on its way does not hold up what follows. */
    private fun pass(from: Socket, to: Socket, count: (Int) -> Unit) {
        val queue = LinkedBlockingQueue<Pair<Long, ByteArray>>(64)
        thread(isDaemon = true) {
            val buffer = ByteArray(64 * 1024)
            try {
                while (true) {
                    val n = from.getInputStream().read(buffer)
                    if (n < 0) break
                    if (silent) continue
                    count(n)
                    queue.put(System.nanoTime() + roundTripMillis * 500_000 to buffer.copyOf(n))
                }
            } catch (_: Exception) {}
            queue.put(0L to ByteArray(0))
        }
        thread(isDaemon = true) {
            try {
                while (true) {
                    val (due, data) = queue.take()
                    if (data.isEmpty()) break
                    TimeUnit.NANOSECONDS.sleep(due - System.nanoTime())
                    to.getOutputStream().write(data)
                }
            } catch (_: Exception) {}
            runCatching { to.close() }
            runCatching { from.close() }
        }
    }

    fun reset() {
        received.set(0)
        requests.set(0)
        connections.set(0)
    }

    /** What a router does, or the change from Wi-Fi to mobile data. New connections still work. */
    fun cut() {
        sockets.forEach { runCatching { it.close() } }
        sockets.clear()
    }

    override fun close() {
        listeners.forEach { it.close() }
        // A port is free only when nobody waits at it any more.
        threads.forEach { it.join(5000) }
        cut()
    }
}
