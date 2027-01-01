package dev.ferro.commander

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import dev.ferro.commander.core.*
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class DownloadDialogTest {
    @get:Rule val ui = createComposeRule()

    @Test fun downloadActionStaysDisabledUntilSpaceIsAvailable() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext.localizedContext()
        val files = ExternalFiles(listOf(Entry(Location("test", "video.mp4"), false, 1024)), false)
        val request = DownloadRequest(files, DownloadSpace(1024, 10), CompletableDeferred())
        ui.setContent { FerroTheme(ThemeConfig()) { DownloadDialog(request, 100) } }
        ui.onNodeWithText(ctx.str(R.string.download_title_no_space)).assertExists()
        ui.onNodeWithText(ctx.str(R.string.download_label_file_size)).assertExists()
        ui.onNodeWithText(ctx.str(R.string.download_label_free_space)).assertExists()
        ui.onNodeWithText(formatBytes(10, ctx.activeLocale())).assertExists()
        ui.onNodeWithText(ctx.str(R.string.action_download_and_open)).assertIsNotEnabled()
        assertFalse(request.answer.isCompleted)
        ui.onNodeWithText(ctx.str(R.string.action_recheck)).performClick()
        assertTrue(request.answer.isCompleted)
    }
}
