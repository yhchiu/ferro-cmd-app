package dev.ferro.commander.core

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.net.SocketFactory

/**
 * Sockets that close themselves as soon as the other side has. SMBJ says goodbye to a server that is
 * gone, and waits for an answer as long as for any other. It sees at once that a closed socket is useless.
 */
internal class WatchedSockets : SocketFactory() {
    private val lost = AtomicBoolean()
    private val action = AtomicReference<(() -> Unit)?>()

    /** Called once, also if it has happened already. */
    fun whenLost(action: () -> Unit) {
        this.action.set(action)
        if (lost.get()) this.action.getAndSet(null)?.invoke()
    }

    private inner class Watched : Socket() {
        private val watched by lazy {
            object : FilterInputStream(super.getInputStream()) {
                override fun read() = watch { super.read() }
                override fun read(buffer: ByteArray, start: Int, length: Int) = watch { `in`.read(buffer, start, length) }
            }
        }

        private inline fun watch(read: () -> Int): Int {
            val result = try { read() } catch (e: SocketTimeoutException) { throw e } catch (e: IOException) {
                end()
                throw e
            }
            if (result < 0) end()
            return result
        }

        private fun end() {
            close()
            lost.set(true)
            action.getAndSet(null)?.invoke()
        }

        override fun getInputStream(): InputStream = watched
    }

    private fun open(target: InetSocketAddress, from: InetSocketAddress? = null) = Watched().apply {
        try {
            if (from != null) bind(from)
            connect(target, 10_000)
        } catch (e: Throwable) {
            close()
            throw e
        }
    }

    override fun createSocket(): Socket = Watched()
    override fun createSocket(host: String, port: Int): Socket = open(InetSocketAddress(host, port))
    override fun createSocket(host: InetAddress, port: Int): Socket = open(InetSocketAddress(host, port))
    override fun createSocket(host: String, port: Int, local: InetAddress?, localPort: Int): Socket =
        open(InetSocketAddress(host, port), InetSocketAddress(local, localPort))
    override fun createSocket(host: InetAddress, port: Int, local: InetAddress?, localPort: Int): Socket =
        open(InetSocketAddress(host, port), InetSocketAddress(local, localPort))
}
