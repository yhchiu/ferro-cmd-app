package dev.ferro.commander.core

import java.util.concurrent.CancellationException

const val DEFAULT_WARNING_MB = 100
private const val MB = 1024L * 1024L

data class DownloadSpace(val required: Long, val available: Long) {
    val sufficient get() = available > 0 && required <= available
}

enum class DownloadAction { Download, Refresh, Cancel }

fun downloadSize(items: List<Entry>): Long = items.fold(0L) { total, item ->
    if (item.size < 0 || item.size > Long.MAX_VALUE - total) throw StorageError("無法確認下載大小")
    total + item.size
}

/** Recheck the actual cache volume after every user decision, before opening a remote stream. */
suspend fun checkDownload(
    items: List<Entry>,
    warningMb: Int,
    freeSpace: () -> Long,
    prompt: suspend (DownloadSpace) -> DownloadAction,
) {
    val size = downloadSize(items)
    val warn = warningMb == 0 || size > warningMb * MB
    var confirmed = false
    while (true) {
        val space = DownloadSpace(size, freeSpace())
        if (space.sufficient && (!warn || confirmed)) return
        when (prompt(space)) {
            DownloadAction.Cancel -> throw CancellationException()
            DownloadAction.Refresh -> confirmed = false
            DownloadAction.Download -> {
                if (!space.sufficient) throw StorageError("本機空間不足，無法下載")
                confirmed = true
            }
        }
    }
}
