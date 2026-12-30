package dev.ferro.commander.core

import org.junit.Assert.*
import org.junit.Test

class SelectionTest {
    private val file = Entry(Location("disk", "Report[1].TXT"), false)
    private val folder = Entry(Location("disk", "Report"), true)

    @Test fun matchesNamesWithLiteralPunctuationAndAnchoredWildcards() {
        fun matches(pattern: String) = NameFilter(pattern, SelectionScope.Both).matches(file)
        assertTrue(matches("port[1]"))
        assertTrue(matches("*.txt"))
        assertTrue(matches("R**p*t[1].*"))
        assertTrue(matches("Report[1].TXT*"))
        assertFalse(matches("port*"))
        assertFalse(matches("*TXT*TXT"))
        assertFalse(matches("Report*Report[1].TXT"))
        assertFalse(matches("Report[2]*"))
    }

    @Test fun scopeRestrictsMatchesAndActionsLeaveUnmatchedSelectionsIntact() {
        val files = NameFilter("*", SelectionScope.Files)
        val folders = NameFilter("re*", SelectionScope.Folders)
        assertTrue(files.matches(file))
        assertFalse(files.matches(folder))
        assertTrue(folders.matches(folder))
        assertFalse(folders.matches(file))
        val one = setOf(file.at)
        val other = setOf(folder.at)
        val both = one + other
        assertEquals(both, applySelection(one, other, SelectionAction.Select))
        assertEquals(other, applySelection(both, one, SelectionAction.Remove))
        assertEquals(other, applySelection(one, both, SelectionAction.Invert))
        assertEquals(both, applySelection(one, other, SelectionAction.Invert))
    }

    @Test fun historyKeepsTwentyUniquePatternsMostRecentFirst() {
        val history = (1..25).map { "$it*" }
        val result = recentPatterns("4*", history)
        assertEquals(20, result.size)
        assertEquals("4*", result.first())
        assertEquals(1, result.count { it == "4*" })
        assertEquals("20*", result.last())
    }
}
