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
        if (encoded.size > limit) throw StorageError("NFS 路徑或檔案名稱過長")
        opaque(encoded)
    }
}

internal class XdrInput(bytes: ByteArray) : DataInputStream(ByteArrayInputStream(bytes)) {
    fun flag() = when (readInt()) {
        0 -> false
        1 -> true
        else -> throw StorageError("NFS 回應格式錯誤")
    }

    fun skipExact(count: Int) {
        if (skipBytes(count) != count) throw EOFException()
    }

    fun opaque(limit: Int): ByteArray {
        val size = readInt()
        if (size !in 0..limit || size > available()) throw StorageError("NFS 回應大小異常")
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

internal class NfsFailure(val code: Int) : StorageError(when (code) {
    1, 13 -> "NFS 拒絕存取，請檢查匯出設定、來源埠限制與 UID/GID"
    2 -> "NFS 找不到路徑"
    17 -> "目的地已存在"
    28, 69 -> "NFS 空間或配額不足"
    30 -> "NFS 此位置為唯讀"
    70 -> "NFS 檔案控制代碼已失效，請重新連線"
    else -> "NFS 操作失敗（$code）"
})

/** RFC 5531 record marking, including replies spanning multiple fragments. */
internal fun DataInputStream.rpcRecord(): ByteArray {
    val result = ByteArrayOutputStream()
    repeat(256) {
        val marker = readInt()
        val length = marker and Int.MAX_VALUE
        if (length > 1024 * 1024 - result.size()) throw StorageError("NFS 回應超過上限")
        result.write(ByteArray(length).also { readFully(it) })
        if (marker < 0) return result.toByteArray()
    }
    throw StorageError("NFS 回應片段過多")
}

/** One outstanding RPC per TCP connection. Never replay a request on an ambiguous network failure. */
internal class NfsRpc(private val profile: RemoteProfile, port: Int) : Closeable {
    private val socket = Socket()
    private val input: DataInputStream
    private val output: DataOutputStream
    private var xid = Random.nextInt()
    val connected get() = !socket.isClosed

    init {
        try {
            socket.connect(InetSocketAddress(profile.host, port), 10000)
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
        try {
            output.writeInt(request.size or Int.MIN_VALUE)
            output.write(request)
            output.flush()
            return XdrInput(input.rpcRecord()).apply {
                check(readInt() == xid && readInt() == 1)
                if (readInt() != 0) throw StorageError("NFS 伺服器拒絕 RPC 請求")
                readInt()
                opaque(400)
                if (readInt() != 0) throw StorageError("伺服器不支援此 NFSv3 程序")
            }
        } catch (e: Exception) {
            close()
            throw e
        }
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
        throw StorageError("無法查詢 NFSv3 掛載埠，請確認 rpcbind 或手動指定掛載埠")
    }
}
