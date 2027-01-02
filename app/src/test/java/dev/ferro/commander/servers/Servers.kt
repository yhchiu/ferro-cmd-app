package dev.ferro.commander.servers

import dev.ferro.commander.core.*
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import org.junit.Assume.assumeTrue

internal const val GIB = 1L shl 30
internal const val MIB = 1L shl 20

/** The servers of tools/with-test-servers.sh, reached directly or through a [Relay]. */
internal object Servers {
    private val host: String? = System.getenv("FERRO_TEST_SERVERS")

    fun require() {
        val running = host != null
        check(running || System.getenv("CI") == null) { "No test servers, see tools/with-test-servers.sh" }
        assumeTrue("No test servers, see tools/with-test-servers.sh", running)
    }

    fun password() = "not-a-secret".toCharArray()

    fun smb(share: String = "Files", port: Int = 1446, relay: Relay? = null) =
        RemoteProfile(relay?.host ?: host!!, share, port = port, username = "tester")
}

/** Counts connections and bytes on their way from the servers. Also slows them down and cuts them. */
internal class Relay(vararg ports: Int) : AutoCloseable {
    /** Another loopback address, because FTP names the ports for its data. */
    val host = "127.0.0.2"
    val received = AtomicLong()
    val connections = AtomicInteger()
    @Volatile var roundTripMillis = 0L
    private val sockets = CopyOnWriteArrayList<Socket>()
    private val listeners = ports.map { port ->
        val target = System.getenv("FERRO_TEST_SERVERS")
        ServerSocket(port, 50, InetAddress.getByName(host)).also { listener ->
            thread(isDaemon = true) {
                while (true) {
                    val near = try { listener.accept() } catch (_: Exception) { break }
                    val far = try { Socket(target, port) } catch (_: Exception) { near.close(); continue }
                    connections.incrementAndGet()
                    for (socket in listOf(near, far)) {
                        socket.tcpNoDelay = true
                        sockets += socket
                    }
                    pass(near, far) {}
                    pass(far, near) { received.addAndGet(it.toLong()) }
                }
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

    /** What a router does, or the change from Wi-Fi to mobile data. New connections still work. */
    fun cut() {
        sockets.forEach { runCatching { it.close() } }
        sockets.clear()
    }

    override fun close() {
        listeners.forEach { it.close() }
        cut()
    }
}
