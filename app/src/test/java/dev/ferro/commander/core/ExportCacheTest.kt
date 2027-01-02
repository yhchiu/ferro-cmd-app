package dev.ferro.commander.core

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CancellationException

class ExportCacheTest {
    @get:Rule val tmp = TemporaryFolder()
    private val source by lazy { LocalStorage("test", "test", tmp.newFolder()) }
    private val files by lazy { FileStore(listOf(source)) }
    private val root by lazy { tmp.newFolder() }
    private val cache by lazy { ExportCache(root, 100) }
    private fun item(size: Int): Entry {
        val at = source.root.child("text")
        source.resolve(at).writeBytes(ByteArray(size))
        return source.stat(at)!!
    }

    @Test fun cacheLimitIncludesPriorBatchesAndFailedDeliveryCanBeDiscarded() {
        val file = item(60)
        val staged = cache.stage(files, listOf(file)) { _, _ -> }
        assertEquals(60L, cache.used())
        assertThrows(StorageError::class.java) { cache.stage(files, listOf(file)) { _, _ -> } }
        cache.discard(staged)
        assertEquals(0L, cache.used())
        assertTrue(source.resolve(file.at).exists())
    }

    @Test fun cancellationAndRestartCleanOnlyUnfinishedOrExpiredBatches() {
        val file = item(10)
        assertThrows(CancellationException::class.java) {
            cache.stage(files, listOf(file)) { _, bytes -> if (bytes > 0) throw CancellationException() }
        }
        assertEquals(emptyList<String>(), root.list()!!.toList())
        // The first of two files is complete already.
        var files = 0
        assertThrows(CancellationException::class.java) {
            cache.stage(this.files, listOf(file, file)) { _, bytes -> if (bytes > 0 && ++files == 2) throw CancellationException() }
        }
        assertEquals(emptyList<String>(), root.list()!!.toList())
        val copy = cache.stage(this.files, listOf(file)) { _, _ -> }.single()
        val batch = File(root, copy.at.path.substringBefore('/'))
        val incomplete = File(root, ".pending-test").also { it.mkdir() }
        File(incomplete, "partial").writeText("old")
        ExportCache(root).clean()
        assertTrue(batch.exists())
        assertFalse(incomplete.exists())
        batch.setLastModified(1)
        cache.clean()
        assertFalse(batch.exists())
    }

    @Test fun oversizedBatchesAreRejectedBeforeOpeningAnyItem() {
        val items = listOf(item(10).copy(size = MAX_EXTRACTED), item(10).copy(size = 1))
        val failure = assertThrows(StorageError::class.java) { ExportCache(root).stage(files, items) { _, _ -> fail() } }
        // Not the message about a lack of room, which would not help by deleting other files.
        assertEquals(ErrorCode.EXPORT_CACHE_LIMIT, failure.code)
        assertEquals(0L, cache.used())
    }
}
