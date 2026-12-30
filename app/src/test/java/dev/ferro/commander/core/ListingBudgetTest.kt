package dev.ferro.commander.core

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CancellationException

class ListingBudgetTest {
    @get:Rule val tmp = TemporaryFolder()
    private val disk by lazy { LocalStorage("test", "test", tmp.root) }
    private var visited = 0
    private fun many(width: Int, dirs: Boolean = false) = object : Storage by disk {
        override fun scan(folder: Location, checkpoint: () -> Unit, visit: (Entry) -> Unit) {
            repeat(200_000) {
                visited++
                visit(Entry(folder.child("file" + it.toString().padStart(width, '0')), dirs))
            }
        }
    }

    @Test fun loginOnlyProbesTheFirstItem() {
        many(8).checkAccess()
        assertEquals(1, visited)
    }

    @Test fun boundsResultsBeforeMaterializingTheDirectory() {
        val store = FileStore(listOf(many(8)))
        val result = store.browse(disk.root, Listing())
        assertEquals(10_000, result.entries.size)
        assertTrue(result.limited)
        assertEquals(10_001, visited)
        assertThrows(ListingLimit::class.java) { store.list(disk.root, Listing()) }
    }

    @Test fun accountsForLongNamesAndUnmatchedDirectories() {
        val result = FileStore(listOf(many(200, true))).browse(disk.root, Listing(query = "absent"))
        assertTrue(result.limited)
        assertTrue(visited in 1..6000)
    }

    @Test fun canFindLateMatchesAndCancelDuringEnumeration() {
        val store = FileStore(listOf(many(8)))
        assertEquals("file00199999", store.list(disk.root, Listing(query = "199999")).single().name)
        visited = 0
        assertThrows(CancellationException::class.java) {
            store.browse(disk.root, Listing()) { if (visited == 42) throw CancellationException() }
        }
        assertEquals(42, visited)
    }

    @Test fun localMutationListingNeverSilentlyTruncates() {
        repeat(10_001) { tmp.newFile("item$it") }
        assertThrows(ListingLimit::class.java) { disk.list(disk.root) }
    }
}
