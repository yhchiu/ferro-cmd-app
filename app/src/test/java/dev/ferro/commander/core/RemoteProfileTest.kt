package dev.ferro.commander.core

import org.junit.Assert.*
import org.junit.Test

class RemoteProfileTest {
    private val profile = RemoteProfile("nas.example", "團隊 文件", guest = true)
    private val root = Location(profile.id)

    @Test fun networkRootsAndPortsAreProtocolSpecific() {
        val ftp = RemoteProfile("files.example", "/", Protocol.FTP, guest = true)
        val sftp = RemoteProfile("files.example", "/home/files", Protocol.SFTP, username = "tester")
        val nfs = RemoteProfile("files.example", "/export", Protocol.NFS)
        assertEquals(listOf(21, 22, 2049), listOf(ftp.port, sftp.port, nfs.port))
        assertFalse(ftp.sameShare(sftp.copy(share = "/", port = 21)))
        assertEquals("/a", ftp.absolute(Location(ftp.id, "a")))
        assertEquals("/home/files/a", sftp.absolute(Location(sftp.id, "a")))
        assertThrows(StorageError::class.java) { ftp.absolute(root) }
        assertThrows(StorageError::class.java) { nfs.absolute(Location(nfs.id), true) }
        for (path in listOf("", "dir", "/../dir", "/dir//x", "/dir/", "/a\r\nb")) {
            assertThrows(StorageError::class.java) { nfs.copy(share = path) }
        }
        assertThrows(StorageError::class.java) { nfs.copy(mountPort = 65536) }
        assertThrows(StorageError::class.java) { nfs.copy(uid = -1) }
        assertThrows(StorageError::class.java) { sftp.copy(guest = true) }
    }

    @Test fun hostShareAndLoginAreSeparateFields() {
        for (host in listOf("", "smb://nas.example", "nas.example:445", "user@nas.example", "a b")) {
            assertThrows(StorageError::class.java) { profile.copy(host = host) }
        }
        for (share in listOf("", ".", "..", "files/dir", "files\\dir", "C:")) {
            assertThrows(StorageError::class.java) { profile.copy(share = share) }
        }
        assertThrows(StorageError::class.java) { profile.copy(guest = false) }
        assertThrows(StorageError::class.java) { profile.copy(port = 65536) }
        assertThrows(StorageError::class.java) { profile.copy(port = 0) }
        assertTrue(profile.sameShare(profile.copy(host = "NAS.EXAMPLE", username = "tester", guest = false)))
        assertFalse(profile.sameShare(profile.copy(port = 1445)))
        assertTrue(profile.copy(host = "2001:db8::1").id == profile.id)
    }

    @Test fun onlyRelativePathsInsideThisShareCanBeUsed() {
        assertEquals("文件\\報告.txt", profile.path(root.child("文件").child("報告.txt")))
        assertEquals("", profile.path(root, allowRoot = true))
        assertThrows(StorageError::class.java) { profile.path(root) }
        assertThrows(StorageError::class.java) { profile.path(Location("other", "copy")) }
        for (name in listOf("file:stream", "x.", "x ", "*.txt", "a?b", "a|b")) {
            assertThrows(StorageError::class.java) { profile.path(root.child(name).child("test")) }
        }
        assertTrue(root.child("Pics").contains(root.child("PICS").child("new"), ignoreCase = true))
        assertFalse(root.child("Pics").contains(root.child("PicsMore"), ignoreCase = true))
    }
}
