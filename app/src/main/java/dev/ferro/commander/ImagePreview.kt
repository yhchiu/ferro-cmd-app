package dev.ferro.commander

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.ferro.commander.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

internal const val IMAGE_LIMIT = 8L * 1024 * 1024
private val formats = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif")
internal val Entry.isPreviewImage get() = extension in formats
data class Picture(val item: Entry, val bitmap: Bitmap)

internal fun Storage.decodePicture(item: Entry, maxEdge: Int): Bitmap {
    if (item.size !in 1..IMAGE_LIMIT || stat(item.at) != item) throw StorageError("圖片過大或已變更")
    val bytes = ByteArray(item.size.toInt())
    val source = if (canSeek(item.at) && this !is ArchiveStorage) openReader(item.at) else read(item.at)
    source.use { input ->
        var done = 0
        while (done < bytes.size) {
            val n = input.read(bytes, done, bytes.size - done)
            if (n <= 0) throw StorageError("圖片內容不完整")
            done += n
        }
        if (input.read() != -1) throw StorageError("圖片大小已變更")
    }
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    if (options.outWidth !in 1..32768 || options.outHeight !in 1..32768 ||
        options.outWidth.toLong() * options.outHeight > 100_000_000L) {
        throw StorageError("圖片尺寸過大或格式不支援")
    }
    options.inJustDecodeBounds = false
    val edge = maxOf(options.outWidth, options.outHeight)
    while (edge > maxEdge * options.inSampleSize.coerceAtLeast(1)) {
        options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
    }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        ?: throw StorageError("無法解碼圖片")
}

private val slots = Semaphore(2)

@Composable internal fun RemoteThumbnail(source: Storage, entry: Entry) {
    val image by produceState<Bitmap?>(null, source, entry) {
        value = withContext(Dispatchers.IO) {
            slots.withPermit {
                try { source.decodePicture(entry, 240) } catch (_: java.io.IOException) { null }
            }
        }
    }
    image?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
}

@Composable fun ImagePreview(picture: Picture, close: () -> Unit) {
    Dialog(close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.safeDrawingPadding()) {
                Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconAction(Icons.Rounded.Close, "關閉圖片預覽", action = close)
                    Column(Modifier.weight(1f)) {
                        Text(picture.item.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("ZIP  ·  ${bytes(picture.item.size)}", color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
                Image(picture.bitmap.asImageBitmap(), "圖片預覽", Modifier.fillMaxWidth().weight(1f),
                    contentScale = ContentScale.Fit)
            }
        }
    }
}
