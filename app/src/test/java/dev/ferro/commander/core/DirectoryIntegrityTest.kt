package dev.ferro.commander.core

import org.apache.commons.net.ftp.parser.MLSxEntryParser
import org.apache.commons.net.ftp.parser.UnixFTPEntryParser
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DirectoryIntegrityTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun malformedFtpRowsNeverBecomeCompleteListings() {
        val rows = mutableListOf<String>()
        val stream = "type=file;size=1; item\r\ninvalid\r\n".byteInputStream()
        assertThrows(StorageError::class.java) {
            readListing(stream, MLSxEntryParser.getInstance(), true) { rows.add(it.name) }
        }
        assertEquals(listOf("item"), rows)
        val header = "total 20\n-rw-r--r-- 1 owner group 10 Jan  1 2025 file\n"
        readListing(header.byteInputStream(), UnixFTPEntryParser(), false) { rows.add(it.name) }
        assertEquals(listOf("item", "file"), rows)
        assertThrows(StorageError::class.java) {
            readListing("x".repeat(16385).byteInputStream(), UnixFTPEntryParser(), false) { fail() }
        }
    }

    @Test fun ftpRejectsMalformedEncodingAndChecksNonEntryRows() {
        val bytes = "type=file; bad".toByteArray() + byteArrayOf(-1)
        assertThrows(java.nio.charset.CharacterCodingException::class.java) {
            readListing(bytes.inputStream(), MLSxEntryParser.getInstance(), true) { fail() }
        }
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            readListing("total 0\n".byteInputStream(), UnixFTPEntryParser(), false,
                { throw java.util.concurrent.CancellationException() }) { fail() }
        }
    }

    @Test fun rejectsUnsupportedPathsBeforePublication() {
        val disk = LocalStorage("disk", "Disk", tmp.root)
        val item = disk.root.child("a:b")
        disk.resolve(item).createNewFile()
        val zip = disk.root.child("archive.zip")
        assertThrows(StorageError::class.java) { FileStore(listOf(disk)).compress(listOf(item), zip) }
        assertNull(disk.stat(zip))
    }

    @Test fun zipWriterRejectsExcessiveAggregatePathsAndRemovesPartialOutput() {
        val disk = LocalStorage("disk", "Disk", tmp.root)
        val dirs = listOf("a", "b").map { disk.root.child(it) }
        for (d in dirs) {
            disk.mkdir(d)
            repeat(3000) { disk.resolve(d.child("a".repeat(180) + it)).createNewFile() }
        }
        val dest = disk.root.child("test.zip")
        assertThrows(ListingLimit::class.java) { FileStore(listOf(disk)).compress(dirs, dest) }
        assertNull(disk.stat(dest))
    }
}
