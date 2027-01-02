package dev.ferro.commander.servers

import dev.ferro.commander.Credentials
import dev.ferro.commander.Relay
import dev.ferro.commander.ServerLogin
import dev.ferro.commander.core.*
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

    fun connect(relay: Relay? = null): RemoteStorage = login(relay).use { it.connect() }

    /** What the app keeps while it is connected. */
    fun login(relay: Relay? = null, password: CharArray = Servers.password()): Login =
        ServerLogin(profile(relay), Credentials(password))

    /** With the connection that the app uses. */
    fun steady(relay: Relay? = null) = login(relay).let { ReconnectingStorage(it.connect(), it) }

    private fun profile(relay: Relay?): RemoteProfile {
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
                profile.copy(hostKey = key)
            }
            FTP -> RemoteProfile(host, "/", Protocol.FTP, ports[0], "tester")
            NFS -> RemoteProfile(host, FOLDER, Protocol.NFS, ports[0], mountPort = ports[1])
            else -> Servers.smb(port = ports[0], relay = relay)
        }
    }
}

internal const val FOLDER = "/srv/storage"

internal fun Storage.item(name: String) = checkNotNull(stat(root.child(name))) { "$name is missing" }

/** What `Places.bin` holds at some places. */
internal fun place(at: Long) = "at %016x\n".format(at)
