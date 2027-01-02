package dev.ferro.commander.core

import java.io.*
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.random.Random

/** XDR primitives for ONC RPC. Bound lengths before allocating or advancing the cursor. */
internal class XdrOutput(private val bytes: ByteArrayOutputStream = ByteArrayOutputStream()) : DataOutputStream(bytes) {
    fun data() = bytes.toByteArray()

    fun opaque(value: ByteArray, start: Int = 0, length: Int = value.size) {
        writeInt(length)
        write(value, start, length)
        repeat((-length) and 3) { writeByte(0) }
    }

    fun string(value: String, limit: Int = 255) {
        val encoded = value.toByteArray()
        if (encoded.size > limit) throw StorageError(ErrorCode.NFS_NAME_TOO_LONG)
        opaque(encoded)
    }
}

internal class XdrInput(bytes: ByteArray) : DataInputStream(ByteArrayInputStream(bytes)) {
    fun flag() = when (readInt()) {
        0 -> false
        1 -> true
        else -> throw StorageError(ErrorCode.NFS_BAD_RESPONSE)
    }

    fun skipExact(count: Int) {
        if (skipBytes(count) != count) throw EOFException()
    }

    fun opaque(limit: Int): ByteArray {
        val size = readInt()
        if (size !in 0..limit || size > available()) throw StorageError(ErrorCode.NFS_BAD_SIZE)
        return ByteArray(size).also {
            readFully(it)
            skipExact((-size) and 3)
        }
    }

    fun name() = opaque(255).decodeToString(throwOnInvalidSequence = true)

    fun status() {
        val code = readInt()
        if (code != 0) throw NfsFailure(code)
    }
}

internal class NfsFailure(val nfsCode: Int) : StorageError(when (nfsCode) {
    1, 13 -> ErrorDetail(ErrorCode.NFS_ACCESS_DENIED)
    2 -> ErrorDetail(ErrorCode.NFS_NOT_FOUND)
    17 -> ErrorDetail(ErrorCode.DESTINATION_EXISTS)
    28, 69 -> ErrorDetail(ErrorCode.NFS_NO_SPACE)
    30 -> ErrorDetail(ErrorCode.NFS_READ_ONLY)
    70 -> ErrorDetail(ErrorCode.NFS_STALE_HANDLE)
    else -> ErrorDetail(ErrorCode.NFS_FAILED, nfsCode)
})

/** RFC 5531 record marking, including replies spanning multiple fragments. */
internal fun DataInputStream.rpcRecord(): ByteArray {
    val result = ByteArrayOutputStream(0)
    repeat(256) {
        val marker = readInt()
        val length = marker and Int.MAX_VALUE
        if (length > 1024 * 1024 - result.size()) throw StorageError(ErrorCode.NFS_RESPONSE_TOO_LARGE)
        val fragment = ByteArray(length).also { readFully(it) }
        if (marker < 0 && result.size() == 0) return fragment
        result.write(fragment)
        if (marker < 0) return result.toByteArray()
    }
    throw StorageError(ErrorCode.NFS_TOO_MANY_FRAGMENTS)
}

/** One outstanding RPC per TCP connection. Never replay a request on an ambiguous network failure. */
internal class NfsRpc(private val profile: RemoteProfile, port: Int, connectMillis: Int = 10000) : Closeable {
    private val socket = Socket()
    private val input: DataInputStream
    private val output: DataOutputStream
    private var xid = Random.nextInt()
    val connected get() = !socket.isClosed
    /** How long to wait for an answer. */
    var patience: Int
        get() = socket.soTimeout
        set(millis) { socket.soTimeout = millis }

    init {
        try {
            socket.connect(InetSocketAddress(profile.host, port), connectMillis)
            socket.soTimeout = 30000
            socket.tcpNoDelay = true
            input = DataInputStream(socket.getInputStream().buffered())
            output = DataOutputStream(socket.getOutputStream().buffered())
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    override fun close() = socket.close()

    @Synchronized fun call(program: Int, version: Int, procedure: Int, arguments: XdrOutput.() -> Unit): XdrInput {
        val request = XdrOutput().apply {
            writeInt(++xid)
            writeInt(0) // CALL
            writeInt(2)
            writeInt(program)
            writeInt(version)
            writeInt(procedure)
            writeInt(1) // AUTH_SYS
            opaque(XdrOutput().apply {
                writeInt(xid)
                string("android")
                writeInt(profile.uid)
                writeInt(profile.gid)
                writeInt(0)
            }.data())
            writeInt(0) // AUTH_NONE verifier
            writeInt(0)
            arguments()
        }.data()
        val accepted: Int
        val reply = try {
            output.writeInt(request.size or Int.MIN_VALUE)
            output.write(request)
            output.flush()
            XdrInput(input.rpcRecord()).apply {
                check(readInt() == xid && readInt() == 1)
                if (readInt() != 0) throw StorageError(ErrorCode.NFS_RPC_REJECTED)
                readInt()
                opaque(400)
                accepted = readInt()
            }
        } catch (e: Exception) {
            close()
            throw e
        }
        // A complete answer, after which the connection can go on.
        if (accepted != 0) throw StorageError(ErrorCode.NFS_PROC_UNSUPPORTED)
        return reply
    }
}

internal const val MOUNT_PROGRAM = 100005

internal fun mountDaemonPort(profile: RemoteProfile, rpcbindPort: Int = 111): Int {
    if (profile.mountPort != 0) return profile.mountPort
    return try {
        NfsRpc(profile, rpcbindPort).use { rpc ->
            rpc.call(100000, 2, 3) {
                writeInt(MOUNT_PROGRAM)
                writeInt(3)
                writeInt(6) // TCP
                writeInt(0)
            }.readInt().also { check(it in 1..65535) }
        }
    } catch (_: Exception) {
        throw StorageError(ErrorCode.NFS_MOUNT_PORT_FAILED)
    }
}
