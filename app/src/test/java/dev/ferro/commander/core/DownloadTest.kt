package dev.ferro.commander.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CancellationException

class DownloadTest {
    private val mb = 1024L * 1024L
    private fun item(size: Long) = Entry(Location("test", "movie"), false, size)

    @Test fun seekableFilesCanStreamWithoutSpaceForAFullCopy() = runBlocking {
        val files = listOf(item(11 * mb))
        assertEquals(DownloadAction.Stream, checkDownload(files, 100, { 0 }, streamable = true) {
            error("Small seekable files stream directly")
        })
        assertEquals(DownloadAction.Stream, checkDownload(files, 1, { 0 }, streamable = true) {
            assertFalse(it.sufficient)
            DownloadAction.Stream
        })
        assertEquals(DownloadAction.Download, checkDownload(files, 100, { 12 * mb }, true, true) {
            DownloadAction.Download
        })
    }

    @Test fun defaultOnlyPromptsAboveOneHundredMegabytes() = runBlocking {
        assertEquals(100, DEFAULT_WARNING_MB)
        val limit = 100 * mb
        checkDownload(listOf(item(limit)), DEFAULT_WARNING_MB, { limit }) { error("Unexpected warning") }
        var calls = 0
        checkDownload(listOf(item(limit + 1)), DEFAULT_WARNING_MB, { limit + 1 }) {
            assertEquals(limit + 1, it.required)
            calls++
            DownloadAction.Download
        }
        assertEquals(1, calls)
    }

    @Test fun customThresholdAppliesToCombinedSizeAndZeroAlwaysAsks() = runBlocking {
        val sizes = mutableListOf<Long>()
        for (limit in listOf(0, 1, 2)) {
            checkDownload(listOf(item(mb), item(10)), limit, { 2 * mb }) {
                sizes.add(it.required)
                DownloadAction.Download
            }
        }
        assertEquals(listOf(mb + 10, mb + 10), sizes)
    }

    @Test fun insufficientSpaceBlocksEvenBelowThresholdAndAfterConfirmation() {
        for (free in listOf(0L, 9L)) {
            assertThrows(StorageError::class.java) {
                runBlocking {
                    checkDownload(listOf(item(10)), 100, { free }) {
                        assertFalse(it.sufficient)
                        DownloadAction.Download
                    }
                }
            }
        }
        val available = listOf(20L, 9L).iterator()
        val decisions = mutableListOf<Boolean>()
        assertThrows(CancellationException::class.java) {
            runBlocking {
                checkDownload(listOf(item(10)), 0, available::next) {
                    decisions.add(it.sufficient)
                    if (it.sufficient) DownloadAction.Download else DownloadAction.Cancel
                }
            }
        }
        assertEquals(listOf(true, false), decisions)
    }

    @Test fun refreshDoesNotGiveImplicitApproval() = runBlocking {
        val available = listOf(2L, 15L, 10L).iterator()
        val states = mutableListOf<DownloadSpace>()
        checkDownload(listOf(item(10)), 0, available::next) {
            states.add(it)
            if (it.sufficient) DownloadAction.Download else DownloadAction.Refresh
        }
        assertEquals(listOf(DownloadSpace(10, 2), DownloadSpace(10, 15)), states)
    }

    @Test fun invalidAndOverflowingSizesAreRejected() {
        assertThrows(StorageError::class.java) { downloadSize(listOf(item(-1))) }
        assertThrows(StorageError::class.java) { downloadSize(listOf(item(Long.MAX_VALUE), item(1))) }
    }
}
