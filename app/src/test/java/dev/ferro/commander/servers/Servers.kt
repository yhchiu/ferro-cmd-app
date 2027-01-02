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
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.sftp.SFTPClient
import net.schmizz.sshj.transport.verification.PromiscuousVerifier
import org.junit.Assume.assumeTrue

internal const val GIB = 1L shl 30
internal const val MIB = 1L shl 20

/** The servers of tools/with-test-servers.sh, reached directly or through a [Relay]. They share one folder. */
internal object Servers {
    val host: String? = System.getenv("FERRO_TEST_SERVERS")

    fun require() {
        val running = host != null
        check(running || System.getenv("CI") == null) { "No test servers, see tools/with-test-servers.sh" }
        assumeTrue("No test servers, see tools/with-test-servers.sh", running)
    }

    fun password() = "not-a-secret".toCharArray()

    fun smb(share: String = "Files", port: Int = 1446, relay: Relay? = null) =
        RemoteProfile(relay?.host ?: host!!, share, port = port, username = "tester")

    /** Does to the files what the app itself cannot, or what somebody else does meanwhile. */
    fun <T> change(action: (SFTPClient) -> T): T = SSHClient().use { ssh ->
        ssh.addHostKeyVerifier(PromiscuousVerifier())
        ssh.connect(host, 2222)
        ssh.authPassword("tester", password())
        ssh.newSFTPClient().use(action)
    }
}

internal enum class Server(vararg val ports: Int) {
    SMB3(1446), SMB2(1447), ENCRYPTED_SMB(1448), SFTP(2222), FTP(2121, *(23000..23029).toList().toIntArray()), NFS(2049, 20048);

    val smb get() = this in setOf(SMB3, SMB2, ENCRYPTED_SMB)

    fun connect(relay: Relay? = null): RemoteStorage {
        val host = relay?.host ?: Servers.host!!
        return when (this) {
            SFTP -> {
                val profile = RemoteProfile(host, FOLDER, Protocol.SFTP, ports[0], "tester")
                val key = try {
                    SftpStorage.connect(profile, charArrayOf()).close()
                    error("The host key has to be confirmed")
                } catch (e: HostKeyRequired) {
                    e.fingerprint
                }
                SftpStorage.connect(profile.copy(hostKey = key), Servers.password())
            }
            FTP -> FtpStorage.connect(RemoteProfile(host, "/", Protocol.FTP, ports[0], "tester"), Servers.password())
            NFS -> NfsStorage.connect(RemoteProfile(host, FOLDER, Protocol.NFS, ports[0], mountPort = ports[1]))
            else -> SmbStorage.connect(Servers.smb(port = ports[0], relay = relay), Servers.password())
        }
    }
}

internal const val FOLDER = "/srv/storage"

internal fun Storage.item(name: String) = checkNotNull(stat(root.child(name))) { "$name is missing" }

/** What `Places.bin` holds at some places. */
internal fun place(at: Long) = "at %016x\n".format(at)

/** Counts connections and bytes on their way from the servers. Also slows them down and cuts them. */
internal class Relay(vararg ports: Int) : AutoCloseable {
    /** Another loopback address, because FTP names the ports for its data. */
    val host = "127.0.0.2"
    val received = AtomicLong()
    val requests = AtomicInteger()
    val connections = AtomicInteger()
    @Volatile var roundTripMillis = 0L
    private val sockets = CopyOnWriteArrayList<Socket>()
    private val listeners = ports.map { ServerSocket(it, 50, InetAddress.getByName(host)) }
    private val threads = listeners.map { listener ->
        thread(isDaemon = true) {
            while (true) {
                val near = try { listener.accept() } catch (_: Exception) { break }
                val far = try { Socket(Servers.host, listener.localPort) } catch (_: Exception) { near.close(); continue }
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
