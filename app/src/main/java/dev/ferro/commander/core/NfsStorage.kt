package dev.ferro.commander.core

import java.io.OutputStream

/** User-space NFSv3 over TCP (RFC 1813). File handles stay inside this session. */
class NfsStorage private constructor(
    override val profile: RemoteProfile,
    private val mountPort: Int,
    private val rootHandle: ByteArray,
    private val rpc: NfsRpc,
) : RemoteStorage {
    override val supportsMove = true
    override val supportsReplace = true
    override val connected get() = rpc.connected
    private val lines = NfsLines(profile, rootHandle, rpc)
    override fun canSeek(file: Location) = file.source == id

    companion object {
        private const val CHUNK = 32768

        fun connect(profile: RemoteProfile): NfsStorage = Protocol.NFS.io {
            require(profile.protocol == Protocol.NFS)
            val port = mountDaemonPort(profile)
            val handle = NfsRpc(profile, port).use { mount ->
                val reply = mount.call(MOUNT_PROGRAM, 3, 1) { string(profile.share, 1024) }
                reply.status()
                val handle = reply.opaque(64)
                val count = reply.readInt()
                check(handle.isNotEmpty() && count in 0..64)
                if (count > 0 && (1..count).none { reply.readInt() == 1 }) {
                    throw StorageError(ErrorCode.NFS_AUTH_SYS_UNSUPPORTED)
                }
                handle
            }
            NfsStorage(profile, port, handle, NfsRpc(profile, profile.port))
        }
    }

    override fun close() {
        rpc.close()
        lines.close()
        runCatching {
            NfsRpc(profile, mountPort).use {
                it.call(MOUNT_PROGRAM, 3, 3) { string(profile.share, 1024) }
            }
        }
    }

    private fun call(procedure: Int, args: XdrOutput.() -> Unit) =
        rpc.call(100003, 3, procedure, args).apply { status() }

    private data class Attr(val type: Int, val size: Long, val modified: Long) {
        fun entry(at: Location) = Entry(at, type == 2, if (type == 1) size else 0, modified)
    }

    private data class Node(val handle: ByteArray, val attr: Attr)

    private fun XdrInput.attributes(): Attr {
        val type = readInt()
        skipExact(16) // mode, nlink, uid, gid
        val size = readLong()
        skipExact(40) // used, rdev, fsid, fileid, atime
        val seconds = readInt().toLong() and 0xffffffffL
        val nanos = readInt()
        skipExact(8) // ctime
        check(size >= 0 && nanos in 0..999999999)
        return Attr(type, size, seconds * 1000 + nanos / 1000000)
    }

    private fun XdrInput.postAttr() = if (flag()) attributes() else null
    private fun attr(handle: ByteArray) = call(1) { opaque(handle) }.attributes()

    private fun lookup(parent: ByteArray, name: String): Node {
        val reply = call(3) { opaque(parent); string(name) }
        val handle = reply.opaque(64)
        return Node(handle, reply.postAttr() ?: attr(handle))
    }

    private fun resolve(at: Location): Node {
        profile.absolute(at)
        if (at.root) return Node(rootHandle, attr(rootHandle))
        var handle = rootHandle
        val parts = at.path.split('/')
        for ((index, name) in parts.withIndex()) {
            val node = lookup(handle, name)
            if (node.attr.type !in 1..2) throw StorageError(ErrorCode.SYMLINK_OR_SPECIAL_UNSUPPORTED)
            if (index == parts.lastIndex) return node
            check(node.attr.type == 2)
            handle = node.handle
        }
        throw StorageError(ErrorCode.NFS_INVALID_PATH)
    }

    private fun directory(at: Location): ByteArray = resolve(at).also { check(it.attr.type == 2) }.handle

    override fun stat(path: Location) = Protocol.NFS.io {
        try {
            resolve(path).attr.entry(path)
        } catch (e: NfsFailure) {
            if (e.nfsCode == 2) null else throw e
        }
    }

    override fun scan(folder: Location, checkpoint: () -> Unit, visit: (Entry) -> Unit) = Protocol.NFS.io {
        val handle = directory(folder)
        var emitted = false
        try {
            entries(folder, handle, {
                emitted = true
                visit(it)
            }, plus = true)
        } catch (e: NfsFailure) {
            if (emitted || e.nfsCode != 10004) throw e // NFS3ERR_NOTSUPP
            entries(folder, handle, visit, plus = false)
        }
    }

    private fun entries(folder: Location, handle: ByteArray, visit: (Entry) -> Unit, plus: Boolean) {
        val seen = mutableSetOf<Long>()
        var cookie = 0L
        var verifier = 0L
        do {
            if (seen.size >= 10_000) throw ListingLimit()
            check(seen.add(cookie))
            val reply = call(if (plus) 17 else 16) {
                opaque(handle)
                writeLong(cookie)
                writeLong(verifier)
                writeInt(CHUNK)
                if (plus) writeInt(CHUNK * 2)
            }
            reply.postAttr()
            verifier = reply.readLong()
            while (reply.flag()) {
                reply.readLong()
                val name = reply.name()
                cookie = reply.readLong()
                val attrs = if (plus) reply.postAttr() else null
                if (plus && reply.flag()) reply.opaque(64)
                if (name == "." || name == "..") continue
                val child = folder.child(name)
                visit((attrs ?: lookup(handle, name).attr).entry(child))
            }
        } while (!reply.flag())
    }

    override fun read(file: Location) = openReader(file)

    override fun openReader(file: Location): RangeReader = Protocol.NFS.io {
        val node = resolve(file)
        check(node.attr.type == 1)
        lines.enter()
        val open = object : RangeReader(node.attr.size) {
            override fun fetch(offset: Long, buffer: ByteArray, start: Int, length: Int) = Protocol.NFS.io {
                lines.use { line, most ->
                    val request = minOf(length, most)
                    val reply = line.call(100003, 3, 6) {
                        opaque(node.handle)
                        writeLong(offset)
                        writeInt(request)
                    }
                    reply.status()
                    reply.postAttr()
                    val count = reply.readInt()
                    reply.flag() // eof
                    val data = reply.opaque(request)
                    check(count == data.size)
                    data.copyInto(buffer, start)
                    count
                }
            }
            override fun release() = lines.leave()
        }
        ReadAhead(open, parallel = 2).apply { entry = node.attr.entry(file) }
    }

    private fun parent(at: Location): ByteArray {
        profile.absolute(at, writable = true)
        return directory(at.parent!!)
    }

    private fun createNode(at: Location, folder: Boolean): ByteArray {
        val dir = parent(at)
        val reply = call(if (folder) 9 else 8) {
            opaque(dir)
            string(at.name)
            if (!folder) writeInt(1) // GUARDED, fail on collision
            writeInt(1)
            writeInt(if (folder) 0x1ed else 0x1a4) // 0755 or 0644
            repeat(5) { writeInt(0) } // uid, gid, size, atime, mtime
        }
        return if (reply.flag()) reply.opaque(64) else lookup(dir, at.name).handle
    }

    override fun mkdir(folder: Location) {
        Protocol.NFS.io { createNode(folder, true) }
    }

    override fun create(file: Location): OutputStream = Protocol.NFS.io {
        val handle = createNode(file, false)
        object : OutputStream() {
            private var position = 0L
            override fun write(b: Int) = write(byteArrayOf(b.toByte()))
            override fun write(b: ByteArray, off: Int, len: Int) = Protocol.NFS.io {
                var done = 0
                while (done < len) {
                    val count = minOf(CHUNK, len - done)
                    val reply = call(7) {
                        opaque(handle)
                        writeLong(position)
                        writeInt(count)
                        writeInt(2) // FILE_SYNC
                        opaque(b, off + done, count)
                    }
                    if (reply.flag()) reply.skipExact(24) // pre_op_attr
                    reply.postAttr()
                    val written = reply.readInt()
                    check(written in 1..count && reply.readInt() == 2)
                    done += written
                    position += written
                }
            }
        }
    }

    override fun delete(item: Location) {
        Protocol.NFS.io {
            val dir = parent(item)
            val node = resolve(item)
            call(if (node.attr.type == 2) 13 else 12) { opaque(dir); string(item.name) }
        }
    }

    override fun move(from: Location, to: Location) = rename(from, to, replace = false)
    override fun replace(temp: Location, to: Location) = rename(temp, to, replace = true)

    @Synchronized private fun rename(from: Location, to: Location, replace: Boolean) {
        Protocol.NFS.io {
            val src = parent(from)
            val dst = parent(to)
            val item = resolve(from)
            val target = stat(to)
            if (replace) check(item.attr.type == 1 && target?.directory == false)
            else if (target != null) throw StorageError(ErrorCode.DESTINATION_EXISTS)
            call(14) {
                opaque(src)
                string(from.name)
                opaque(dst)
                string(to.name)
            }
        }
    }

    override fun setModified(item: Location, millis: Long) {
        runCatching {
            profile.absolute(item, true)
            val file = resolve(item)
            call(2) {
                opaque(file.handle)
                repeat(5) { writeInt(0) }
                writeInt(2) // SET_TO_CLIENT_TIME
                writeInt((millis / 1000).toInt())
                writeInt((millis % 1000).toInt() * 1000000)
                writeInt(0) // no sattrguard
            }
        }
    }
}
