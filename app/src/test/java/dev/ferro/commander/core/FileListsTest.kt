package dev.ferro.commander.core

import java.time.ZoneOffset
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileListsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val disk by lazy { LocalStorage("output", "Output", tmp.newFolder()) }
    private val files by lazy { FileStore(listOf(disk)) }
    private val target = Location("output", "清單.txt")
    private val entries = listOf(
        Entry(Location("a", "folder/文字.txt"), false, 42, 1000),
        Entry(Location("a", "資料"), true),
        Entry(Location("a", "empty"), false),
    )

    @Test fun simpleOutputPreservesOrderWithoutHeader() {
        files.writeFileList(entries, target, ListFormat.Simple)
        assertEquals("文字.txt\n資料/\nempty\n", files.readText(target))
    }

    @Test fun detailedOutputIncludesPathsByteSizesAndLocalTime() {
        files.writeFileList(entries, target, ListFormat.Detailed, zone = ZoneOffset.ofHours(8))
        assertEquals("folder/文字.txt\t42 B\t1970-01-01 08:00:01\n資料/\t-\t-\nempty\t0 B\t-\n",
            files.readText(target))
    }

    @Test fun cancelledExportLeavesNoPartialFile() {
        assertThrows(CancellationException::class.java) {
            files.writeFileList(entries, target, ListFormat.Simple, progress = { at, _ ->
                if (at.name == "資料") throw CancellationException()
            })
        }
        assertNull(disk.stat(target))
    }
}
