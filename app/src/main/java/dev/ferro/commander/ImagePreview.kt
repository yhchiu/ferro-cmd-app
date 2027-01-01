package dev.ferro.commander

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.ColorSpace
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.ferro.commander.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

private val slots = Semaphore(2)
private val formats = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif")
internal val Entry.isPreviewImage get() = extension in formats
data class Picture(val item: Entry, val bitmap: Bitmap)

internal suspend fun Storage.decodePicture(item: Entry, maxEdge: Int): Bitmap = slots.withPermit {
    try {
        decodeSample(item, maxEdge)
    } catch (_: OutOfMemoryError) {
        throw StorageError(ErrorCode.IMAGE_OOM)
    }
}

private suspend fun Storage.decodeSample(item: Entry, maxEdge: Int): Bitmap {
    if (item.size !in 1..IMAGE_LIMIT || stat(item.at) != item) throw StorageError(ErrorCode.IMAGE_TOO_LARGE_OR_CHANGED)
    val bytes = ByteArray(item.size.toInt())
    val source = if (canSeek(item.at) && this !is ArchiveStorage) openReader(item.at) else read(item.at)
    source.use { input ->
        var done = 0
        while (done < bytes.size) {
            currentCoroutineContext().ensureActive()
            val n = input.read(bytes, done, minOf(65536, bytes.size - done))
            if (n <= 0) throw StorageError(ErrorCode.IMAGE_INCOMPLETE)
            done += n
        }
        if (input.read() != -1) throw StorageError(ErrorCode.IMAGE_SIZE_CHANGED)
    }
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    val maxPixels = when (options.outMimeType) {
        "image/jpeg", "image/png", "image/webp" -> 100_000_000L
        else -> 16_000_000L
    }
    options.inSampleSize = sampleSize(options.outWidth, options.outHeight, maxEdge, maxPixels)
    options.inJustDecodeBounds = false
    options.inPreferredConfig = Bitmap.Config.ARGB_8888
    options.inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
    currentCoroutineContext().ensureActive()
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        ?: throw StorageError(ErrorCode.IMAGE_DECODE_FAILED)
    if (bitmap.allocationByteCount > BITMAP_LIMIT || maxOf(bitmap.width, bitmap.height) > maxEdge) {
        bitmap.recycle()
        throw StorageError(ErrorCode.IMAGE_BITMAP_LIMIT)
    }
    val exif = runCatching { bytes.inputStream().boundedExif(item.size) }.getOrNull() ?: return bitmap
    if (!exif.isFlipped && exif.rotationDegrees == 0) return bitmap
    val matrix = Matrix().apply {
        if (exif.isFlipped) postScale(-1f, 1f)
        postRotate(exif.rotationDegrees.toFloat())
    }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        .also { if (it !== bitmap) bitmap.recycle() }
}

@Composable internal fun Thumbnail(source: Storage, entry: Entry) {
    val image by produceState<Bitmap?>(null, source, entry) {
        value = null
        value = withContext(Dispatchers.IO) {
            try {
                source.decodePicture(entry, 240)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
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
                    IconAction(Icons.Rounded.Close, stringResource(R.string.cd_close_image_preview), action = close)
                    Column(Modifier.weight(1f)) {
                        Text(picture.item.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(bytes(picture.item.size), color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
                Image(picture.bitmap.asImageBitmap(), stringResource(R.string.cd_image_preview),
                    Modifier.fillMaxWidth().weight(1f), contentScale = ContentScale.Fit)
            }
        }
    }
}
