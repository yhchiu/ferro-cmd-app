package dev.ferro.commander.core

import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class RenameRulesTest {
    private val instant = Instant.parse("2025-03-04T18:09:02Z").toEpochMilli()
    private fun format(
        name: String, rules: RenameRules = RenameRules(), index: Int = 0, directory: Boolean = false,
    ): String {
        val item = Entry(Location("disk", "root/sub/$name"), directory, 42, instant)
        return RenameFormatter(rules, 23, instant + 1000, instant + 2000, ZoneOffset.UTC,
            exif = { instant + 3000 }, environment = { "ABC" }).target(item, index).name
    }

    @Test fun masksKeepExtensionsDotfilesAndDottedDirectoriesIntact() {
        listOf("file", ".hidden", "a.tar.gz", "file.").forEach { assertEquals(it, format(it)) }
        assertEquals("data.v2", format("data.v2", directory = true))
        assertEquals("pre-a.tar.GZ", format("a.tar.gz", RenameRules("pre-[N]", "[U][E]")))
        assertEquals("a.tar", format("a.tar.gz", RenameRules(extension = "")))
        assertEquals("[]-sub-root-42-a.txt", format("a.txt", RenameRules("[[][]]-[P]-[G]-[S]-[A]", "")))
    }

    @Test fun unicodeRangesAndPaddingCountSingleCodePoints() {
        val rule = RenameRules("[N1-2]-[N3,2]-[N-3-2]-[N2--2]-[N-2-]-[E1]-[P2-]", "")
        assertEquals("文🙂-字a-字a-🙂字a-ab-T-ub", format("文🙂字ab.TXT", rule))
        assertEquals("000bc-   bc", format("abc", RenameRules("[N02-6]-[N 2-6]")))
    }

    @Test fun countersSupportStepsGroupingWidthAndLetters() {
        val rule = RenameRules("[C]_[C10+5:3]_[C+1/3]_[C:a]_[Caa+1]")
        assertEquals("5_030_2_05_ae", format("x", rule, 4))
        assertEquals("09", format("x", RenameRules("[C]", start = "11", step = "-2", width = "2"), 1))
        assertEquals("AA", format("x", RenameRules("[CZ]"), 1))
    }

    @Test fun timeSourcesCaseAndRandomDigitsUseOnePreviewSnapshot() {
        assertEquals("20250304_180902_pm-03-04-05",
            format("x", RenameRules("[YMD]_[hms]_[i]-[T2][s]-[T3][s]-[T4][s]")))
        assertEquals("AB-Two Words-two words", format("two words", RenameRules("[%name%1-2]-[F][N]-[L][N]")))
        assertTrue(format("x", RenameRules("[R6]")).matches(Regex("""\d{6}""")))
    }

    @Test fun replacementRunsAfterMaskAndHonorsCaseFirstOnlyAndExtension() {
        val rules = RenameRules(name = "x[N]", find = "x", replacement = "y")
        assertEquals("yyy.X", format("Xx.X", rules))
        assertEquals("yXy.y", format("Xx.x", rules.copy(matchCase = true, includeExtension = true)))
        assertEquals("yXx.X", format("Xx.X", rules.copy(firstOnly = true)))
        assertEquals("ba", format("ab", RenameRules(find = "a|b", replacement = "b|a")))
        assertEquals("c-abc.txt", format("abc", RenameRules("abc.txt", "", "ab?", "?-abc")))
        assertEquals("123.jpg", format("IMG123.jpg", RenameRules(find = "IMG*", replacement = "*")))
    }

    @Test fun regexGroupsAndWholeNameReplacement() {
        val rules = RenameRules(find = """([a-z]+)-(\d+)""", replacement = "$2_$1", regex = true)
        assertEquals("!23_report!.txt", format("!report-23!.txt", rules))
        assertEquals("23_report.txt", format("!report-23!.txt", rules.copy(substitute = true)))
        assertThrows(StorageError::class.java) { format("x", rules.copy(find = "[")) }
    }

    @Test fun invalidMasksAndEscapingPathsFailBeforeWriting() {
        for (mask in listOf("[N", "[C+2/0]", "[N0]", "[Q]", "../x", "/x", "x//y", "x\\z", "")) {
            assertThrows(mask, StorageError::class.java) { format("test", RenameRules(mask)) }
        }
    }
}
