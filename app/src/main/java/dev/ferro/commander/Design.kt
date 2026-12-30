package dev.ferro.commander

import android.text.format.DateUtils
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.ferro.commander.core.Entry
import dev.ferro.commander.core.LocalStorage
import java.text.SimpleDateFormat
import java.util.*

private val day = SimpleDateFormat("yyyy/MM/dd  HH:mm", Locale.TAIWAN)
fun dateText(time: Long): String = when {
    time <= 0 -> "日期不明"
    DateUtils.isToday(time) -> "今天  " + SimpleDateFormat("HH:mm", Locale.TAIWAN).format(Date(time))
    else -> day.format(Date(time))
}

fun bytes(size: Long): String {
    if (size < 1024) return "$size B"
    var number = size.toDouble()
    for (unit in listOf("KB", "MB", "GB", "TB")) {
        number /= 1024
        if (number < 1024 || unit == "TB") return String.format(Locale.US, "%.1f %s", number, unit)
    }
    return ""
}

val Day = lightColorScheme(
    primary = Color(0xff006e60), onPrimary = Color.White, primaryContainer = Color(0xffd3f3ea),
    onPrimaryContainer = Color(0xff005347), secondary = Color(0xff526371),
    background = Color(0xfff7f9fb), surface = Color.White, surfaceContainer = Color(0xfff0f4f6),
    surfaceContainerHigh = Color(0xfff2f6f8), surfaceContainerLow = Color(0xfff7f9fb),
    onSurface = Color(0xff172736), onBackground = Color(0xff172736),
    onSurfaceVariant = Color(0xff596978), outlineVariant = Color(0xffe1e7ec)
)
val Night = darkColorScheme(
    primary = Color(0xff78dec7), onPrimary = Color(0xff00372e), primaryContainer = Color(0xff124b44),
    onPrimaryContainer = Color(0xffa5efdf), secondary = Color(0xffb6c6d5),
    background = Color(0xff11191f), surface = Color(0xff141f26), surfaceContainer = Color(0xff233038),
    surfaceContainerLow = Color(0xff1d2931), surfaceContainerHigh = Color(0xff25353d),
    onSurface = Color(0xfff0f5f7), onSurfaceVariant = Color(0xffafbdc8), outlineVariant = Color(0xff2e3b44)
)
val colors @Composable get() = MaterialTheme.colorScheme

@Composable fun IconAction(icon: ImageVector, label: String, tint: Color = colors.onSurface, action: () -> Unit) {
    IconButton(onClick = action) { Icon(icon, label, tint = tint) }
}

@Composable fun FolderArt(size: Dp, papers: Boolean = false) {
    Canvas(Modifier.size(size)) {
        scale(this.size.width / 48f, pivot = Offset.Zero) {
            val back = Path().apply {
                moveTo(2f, 12f)
                quadraticTo(2f, 7f, 7f, 7f)
                lineTo(18f, 7f)
                cubicTo(22f, 7f, 22f, 12f, 26f, 12f)
                lineTo(40f, 12f)
                quadraticTo(45f, 12f, 45f, 17f)
                lineTo(45f, 35f)
                quadraticTo(45f, 41f, 40f, 41f)
                lineTo(7f, 41f)
                quadraticTo(2f, 41f, 2f, 36f)
                close()
            }
            drawPath(back, Color(0xffe89525))
            if (papers) {
                drawRoundRect(Color(0xff239486), Offset(12f, 3f), Size(26f, 29f), CornerRadius(2f))
                drawRoundRect(Color(0xffedf8f6), Offset(8f, 6f), Size(25f, 22f), CornerRadius(2f))
                drawRoundRect(Color(0xff74baaf), Offset(12f, 10f), Size(12f, 1.6f), CornerRadius(1f))
                drawRoundRect(Color(0xffbddbd6), Offset(12f, 14f), Size(17f, 1.6f), CornerRadius(1f))
            } else {
                drawRoundRect(Color(0xffffe6ae), Offset(6f, 15f), Size(36f, 10f), CornerRadius(2f))
            }
            val front = Path().apply {
                moveTo(2f, 36f)
                lineTo(4f, 21f)
                quadraticTo(4.3f, 18f, 8f, 18f)
                lineTo(43f, 18f)
                quadraticTo(48f, 18f, 47f, 23f)
                lineTo(45f, 37f)
                quadraticTo(44f, 41f, 40f, 41f)
                lineTo(7f, 41f)
                quadraticTo(2f, 41f, 2f, 36f)
            }
            drawPath(front, Brush.verticalGradient(listOf(Color(0xffffd065), Color(0xffffb132)), 18f, 41f))
        }
    }
}

@Composable fun EntryIcon(vm: CommanderModel, item: Entry, size: Dp, selected: Boolean = false) {
    if (selected) {
        Box(Modifier.size(size).clip(RoundedCornerShape(12.dp)).background(colors.primary), Alignment.Center) {
            Icon(Icons.Rounded.Check, null, tint = colors.onPrimary)
        }
    } else if (item.directory) {
        FolderArt(size)
    } else {
        val (icon, color) = when (item.extension) {
            "png", "jpg", "jpeg", "gif", "webp", "heic", "bmp" -> Icons.Rounded.Image to Color(0xff249977)
            "mp3", "wav", "aac", "flac", "ogg", "m4a" -> Icons.Rounded.MusicNote to Color(0xffb45cbd)
            "mp4", "mkv", "mov", "webm", "avi" -> Icons.Rounded.Movie to Color(0xff8866da)
            "pdf" -> Icons.Rounded.PictureAsPdf to Color(0xffe06153)
            "zip", "7z", "tar", "rar", "gz" -> Icons.Rounded.FolderZip to Color(0xffd78b20)
            "apk" -> Icons.Rounded.Android to Color(0xff4b9d42)
            "csv", "xls", "xlsx" -> Icons.Rounded.TableChart to Color(0xff298c72)
            "txt", "md", "doc", "docx", "json", "log" -> Icons.Rounded.Description to Color(0xff4088de)
            else -> Icons.AutoMirrored.Rounded.InsertDriveFile to Color(0xff768698)
        }
        Box(Modifier.size(size).clip(RoundedCornerShape(11.dp)).background(color.copy(alpha = .14f)), Alignment.Center) {
            Icon(icon, null, Modifier.size(size * .62f), tint = color)
            if (icon == Icons.Rounded.Image) {
                val source = vm.store.sources.find { it.id == item.at.source }
                if (source is LocalStorage) {
                    val file = androidx.compose.runtime.remember(item) { runCatching { source.resolve(item.at) }.getOrNull() }
                    AsyncImage(file, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else if (source != null && source.canSeek(item.at) && vm.grid && item.size in 1..262144L) {
                    RemoteThumbnail(source, item)
                }
            }
        }
    }
}
