package dev.ferro.commander

import dev.ferro.commander.core.*
import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class ErrorMappingTest {
    @Test fun everyErrorCodeHasMappingAndEnglishDebugText() {
        for (code in ErrorCode.entries) {
            assertTrue("${code.name} debug text must not be blank", code.english.isNotBlank())
            assertNotEquals("${code.name} must map to a string resource", 0, code.stringRes())
        }
    }

    @Test fun errorDetailFormatsArgumentsAndNestedDetails() {
        val inner = ErrorDetail(ErrorCode.RENAME_DUPLICATE_TARGET)
        val outer = ErrorDetail(ErrorCode.RENAME_ITEM_FAILED, "a.txt", inner)
        val err = StorageError(outer)
        assertEquals(ErrorCode.RENAME_ITEM_FAILED, err.code)
        assertTrue(err.message!!.contains("a.txt"))
        assertTrue(err.message!!.contains(ErrorCode.RENAME_DUPLICATE_TARGET.english))
    }

    @Test fun orderListFormatAndSelectionScopeHaveStringResources() {
        Order.entries.forEach { assertNotEquals(0, it.labelRes()) }
        ListFormat.entries.forEach { assertNotEquals(0, it.labelRes()) }
        SelectionScope.entries.forEach { assertNotEquals(0, it.labelRes()) }
        AppearanceMode.entries.forEach { assertNotEquals(0, it.labelRes()) }
        ThemePreset.entries.forEach { assertNotEquals(0, it.labelRes()) }
        AppLanguage.entries.forEach { assertNotEquals(0, it.labelRes()) }
    }

    @Test fun appLanguageParsesIdsAndTags() {
        assertEquals(AppLanguage.System, AppLanguage.fromId(null))
        assertEquals(AppLanguage.System, AppLanguage.fromId("unknown"))
        assertEquals(AppLanguage.English, AppLanguage.fromId("en"))
        assertEquals(AppLanguage.TraditionalChinese, AppLanguage.fromId("zh-Hant"))
        assertEquals(AppLanguage.SimplifiedChinese, AppLanguage.fromId("zh-Hans"))

        assertEquals(AppLanguage.English, AppLanguage.fromTag("en-US"))
        assertEquals(AppLanguage.TraditionalChinese, AppLanguage.fromTag("zh-TW"))
        assertEquals(AppLanguage.TraditionalChinese, AppLanguage.fromTag("zh-HK"))
        assertEquals(AppLanguage.TraditionalChinese, AppLanguage.fromTag("zh-Hant-TW"))
        assertEquals(AppLanguage.SimplifiedChinese, AppLanguage.fromTag("zh-CN"))
        assertEquals(AppLanguage.SimplifiedChinese, AppLanguage.fromTag("zh-SG"))
        assertEquals(AppLanguage.SimplifiedChinese, AppLanguage.fromTag("zh-Hans-CN"))
        assertEquals(AppLanguage.System, AppLanguage.fromTag("ja-JP"))
    }

    @Test fun formattersRespectLocaleSeparators() {
        assertEquals("1,048,576", formatNumber(1_048_576L, Locale.US))
        assertEquals("1,048,576", formatNumber(1_048_576L, Locale.TAIWAN))
        assertEquals("1,048,576", formatNumber(1_048_576L, Locale.SIMPLIFIED_CHINESE))
        assertEquals("1.048.576", formatNumber(1_048_576L, Locale.GERMANY))

        assertEquals("512 B", formatBytes(512, Locale.US))
        assertEquals("1.5 KB", formatBytes(1536, Locale.US))
        assertEquals("1,5 KB", formatBytes(1536, Locale.GERMANY))
        assertEquals("1.0 MB", formatBytes(1024L * 1024L, Locale.US))
    }
}
