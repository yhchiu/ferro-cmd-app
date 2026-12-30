package dev.ferro.commander

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import dev.ferro.commander.core.*
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class DownloadDialogTest {
    @get:Rule val ui = createComposeRule()

    @Test fun downloadActionStaysDisabledUntilSpaceIsAvailable() {
        val files = ExternalFiles(listOf(Entry(Location("test", "video.mp4"), false, 1024)), false)
        val request = DownloadRequest(files, DownloadSpace(1024, 10), CompletableDeferred())
        ui.setContent { DownloadDialog(request, 100) }
        ui.onNodeWithText("本機空間不足").assertExists()
        ui.onNodeWithText("檔案大小").assertExists()
        ui.onNodeWithText("本機剩餘空間").assertExists()
        ui.onNodeWithText("10 B").assertExists()
        ui.onNodeWithText("下載後開啟").assertIsNotEnabled()
        assertFalse(request.answer.isCompleted)
        ui.onNodeWithText("重新檢查").performClick()
        assertTrue(request.answer.isCompleted)
    }
}
