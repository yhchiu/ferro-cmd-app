package dev.ferro.commander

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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.ferro.commander.core.Entry
import dev.ferro.commander.core.IMAGE_LIMIT
import dev.ferro.commander.core.LocalStorage

val colors @Composable get() = MaterialTheme.colorScheme

@Composable fun IconAction(icon: ImageVector, label: String, tint: Color = colors.onSurface, action: () -> Unit) {
    IconButton(onClick = action) { Icon(icon, label, tint = tint) }
}

@Composable fun FolderArt(size: Dp, papers: Boolean = false, folderColors: FolderColors = ferroColors.folder) {
    val accent = folderColors.paperAccent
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
            drawPath(back, folderColors.back)
            if (papers) {
                drawRoundRect(accent, Offset(12f, 3f), Size(26f, 29f), CornerRadius(2f))
                drawRoundRect(Color(0xFFEDF8F6), Offset(8f, 6f), Size(25f, 22f), CornerRadius(2f))
                drawRoundRect(accent.copy(alpha = 0.65f), Offset(12f, 10f), Size(12f, 1.6f), CornerRadius(1f))
                drawRoundRect(accent.copy(alpha = 0.35f), Offset(12f, 14f), Size(17f, 1.6f), CornerRadius(1f))
            } else {
                drawRoundRect(folderColors.sheet, Offset(6f, 15f), Size(36f, 10f), CornerRadius(2f))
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
            drawPath(front, Brush.verticalGradient(listOf(folderColors.frontTop, folderColors.frontBottom), 18f, 41f))
        }
    }
}

internal fun fileIconVector(extension: String): ImageVector = when (extension) {
    "png", "jpg", "jpeg", "gif", "webp", "heic", "heif", "avif", "bmp" -> Icons.Rounded.Image
    "mp3", "wav", "aac", "flac", "ogg", "m4a" -> Icons.Rounded.MusicNote
    "mp4", "mkv", "mov", "webm", "avi" -> Icons.Rounded.Movie
    "pdf" -> Icons.Rounded.PictureAsPdf
    "zip", "7z", "tar", "rar", "gz" -> Icons.Rounded.FolderZip
    "apk" -> Icons.Rounded.Android
    "csv", "xls", "xlsx" -> Icons.Rounded.TableChart
    "txt", "md", "doc", "docx", "json", "log" -> Icons.Rounded.Description
    else -> Icons.AutoMirrored.Rounded.InsertDriveFile
}

@Composable fun EntryIcon(vm: CommanderModel, item: Entry, size: Dp, selected: Boolean = false) {
    val chrome = ferroColors.chrome
    if (selected) {
        Box(Modifier.size(size).clip(RoundedCornerShape(12.dp)).background(chrome.selectedBadgeContainer), Alignment.Center) {
            Icon(Icons.Rounded.Check, null, tint = chrome.onSelectedBadge)
        }
    } else if (item.directory) {
        FolderArt(size)
    } else {
        val icon = fileIconVector(item.extension)
        val color = ferroColors.files.colorFor(item.extension)
        Box(Modifier.size(size).clip(RoundedCornerShape(11.dp)).background(color.copy(alpha = .14f)), Alignment.Center) {
            Icon(icon, null, Modifier.size(size * .62f), tint = color)
            if (icon == Icons.Rounded.Image) {
                val source = vm.store.sources.find { it.id == item.at.source }
                val limit = if (source is LocalStorage) IMAGE_LIMIT else if (vm.grid) 262144L else 0L
                if (source != null && item.size in 1..limit && source.canSeek(item.at)) {
                    Thumbnail(source, item)
                }
            }
        }
    }
}
