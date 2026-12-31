package dev.ferro.commander

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class ArchiveBrowserTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private fun text(label: String) = ui.onNodeWithText(label)
    private fun icon(label: String) = ui.onNodeWithContentDescription(label)
    private fun await(label: String) {
        ui.waitUntil(15_000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun browseSearchPreviewAndCopySelectionAcrossPanes() {
        val root = File(ui.activity.filesDir, PRIVATE)
        val archive = File(root, "Examples.zip")
        val outputs = listOf(File(root, "alpha.txt"), File(root, "beta.txt"))
        assertFalse(archive.exists() || outputs.any { it.exists() })
        try {
            ZipOutputStream(archive.outputStream()).use { zip ->
                for (name in listOf("beta", "alpha", "gamma")) {
                    zip.putNextEntry(ZipEntry("Samples/$name.txt"))
                    zip.write(name.toByteArray())
                    zip.closeEntry()
                }
            }
            text("重新整理").performClick()
            await(archive.name)
            text(archive.name).performClick()
            await("ZIP 唯讀")
            text("全部解壓").assertExists()
            icon("搜尋").performClick()
            ui.onNode(hasSetTextAction()).performTextInput("beta")
            await("beta.txt")
            text("alpha.txt").assertDoesNotExist()
            icon("關閉搜尋").performClick()
            await("Samples")
            text("Samples").performClick()
            await("alpha.txt")
            icon("切換為遞減").performClick()
            icon("切換為遞增").assertExists()
            ui.activityRule.scenario.recreate()
            await("beta.txt")
            text("alpha.txt").performClick()
            await("UTF-8  ·  唯讀預覽")
            icon("文字內容").assertTextContains("alpha")
            text("儲存").assertDoesNotExist()
            icon("關閉編輯器").performClick()
            icon("選取 alpha.txt").performClick()
            icon("選取 beta.txt").performClick()
            text("移動").assertDoesNotExist()
            text("刪除").assertDoesNotExist()
            text("複製").performClick()
            text("貼到這裡").performClick()
            ui.waitUntil(10_000) { outputs.all { it.exists() && it.readText() == it.nameWithoutExtension } }
            assertFalse(File(root, "gamma.txt").exists())
            text("A").performClick()
            icon("上一層").performClick()
            await("Samples")
            icon("上一層").performClick()
            await(archive.name)
            text("ZIP 唯讀").assertDoesNotExist()
        } finally {
            outputs.forEach { it.delete() }
            archive.delete()
        }
    }

    private fun inspectLargeLog() {
        await("events.log")
        text("events.log").performClick()
        await("位元組 0 至 16384（不含） / 5368709120")
        text("檔尾").performClick()
        ui.waitUntil(20_000) {
            ui.onAllNodesWithText("END-OF-LOG", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithTag("fileRows").performScrollToIndex(0)
        text("檔尾").performClick()
        ui.waitUntil(20_000) {
            ui.onAllNodesWithText("END-OF-LOG", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        text("上一頁").performClick()
        await("位元組 5368676352 至 5368692736（不含） / 5368709120")
        repeat(2) {
            text("切換十六進位").assertIsEnabled().performClick()
            await("切換文字")
            text("切換文字").assertIsEnabled().performClick()
            await("切換十六進位")
        }
        icon("關閉分頁檢視").performClick()
    }

    @Test fun browseSparseLog() {
        val file = File(File(ui.activity.filesDir, PRIVATE), "events.log")
        assertTrue(file.createNewFile())
        try {
            java.io.RandomAccessFile(file, "rw").use {
                it.seek((5L shl 30) - 11)
                it.writeBytes("END-OF-LOG\n")
            }
            text("重新整理").performClick()
            inspectLargeLog()
        } finally {
            file.delete()
        }
    }

    @Test fun browseRemoteZipPreviewImageAndCancelBulkExtraction() {
        val port = InstrumentationRegistry.getArguments().getString("zipPort")
        assumeTrue(port != null)
        val model = ui.runOnIdle { androidx.lifecycle.ViewModelProvider(ui.activity)[CommanderModel::class.java] }
        val existing = model.remotes.saved.map { it.id }
        text("位置").performClick()
        text("新增 Samba 連線").performClick()
        ui.onNodeWithTag("smbHost").performTextReplacement("localhost")
        ui.onNodeWithTag("smbPort").performTextReplacement(port!!)
        ui.onNodeWithTag("smbShare").performTextReplacement("Public")
        ui.onNodeWithTag("smbGuest").performClick()
        text("連線").performClick()
        if (InstrumentationRegistry.getArguments().getString("largeZipPort") == port) {
            await("Big.zip")
            text("Big.zip").performClick()
            inspectLargeLog()
            icon("上一層").performClick()
        }
        await("Library.zip")
        text("Library.zip").performClick()
        await("Samples")
        text("Samples").performClick()
        await("Tiny.txt")
        text("Tiny.txt").performClick()
        await("UTF-8  ·  唯讀預覽")
        icon("文字內容").assertTextContains("Hello from the Samba ZIP", substring = true)
        icon("關閉編輯器").performClick()
        text("Picture.png").performClick()
        ui.waitUntil(10_000) { ui.onAllNodesWithContentDescription("圖片預覽").fetchSemanticsNodes().isNotEmpty() }
        icon("關閉圖片預覽").performClick()
        text("全部解壓").performClick()
        text("確定").performClick()
        await("確認解壓縮")
        text("取消").performClick()
        icon("上一層").performClick()
        await("Media")
        text("Media").performClick()
        await("Huge.bin")
        text("Huge.bin").performClick()
        await("選擇開啟方式")
        text("串流開啟").assertIsEnabled()
        text("取消").performClick()
        val added = model.remotes.saved.single { it.id !in existing }
        ui.runOnIdle { model.disconnect(added.id, forget = true) }
        ui.waitUntil(5000) { model.remotes[added.id] == null }
    }
}
