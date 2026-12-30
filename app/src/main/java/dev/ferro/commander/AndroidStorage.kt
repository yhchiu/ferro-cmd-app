package dev.ferro.commander

import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.MatrixCursor
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.storage.StorageManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.net.toUri
import dev.ferro.commander.core.*
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID
import java.util.concurrent.TimeUnit

const val PRIVATE = "workspace"
const val INTERNAL = "primary"
private const val EXPORTS = "exports"

fun Context.mountedStorage(): List<LocalStorage> = buildList {
    if (Environment.isExternalStorageManager()) {
        for (volume in getSystemService(StorageManager::class.java).storageVolumes) {
            val base = volume.directory ?: continue
            val id = if (volume.isPrimary) INTERNAL else volume.uuid ?: continue
            val label = if (volume.isPrimary) "內部儲存空間" else volume.getDescription(this@mountedStorage)
            add(LocalStorage(id, label, base))
        }
    }
    add(LocalStorage(PRIVATE, "私人空間", File(filesDir, PRIVATE).apply { mkdirs() }))
}

fun Context.requestAccess() {
    val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, "package:$packageName".toUri())
    runCatching { startActivity(intent) }.recoverCatching {
        startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
    }.onFailure { Toast.makeText(this, "請在系統設定中允許管理所有檔案", Toast.LENGTH_LONG).show() }
}

internal fun mime(name: String): String =
    MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.').lowercase())
        ?: "application/octet-stream"

private fun Context.exports() = LocalStorage(EXPORTS, "分享暫存", File(cacheDir, EXPORTS).apply { mkdirs() })

internal fun Context.expireExports() {
    val cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)
    File(cacheDir, EXPORTS).listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.deleteRecursively() }
}

/** Give other apps a seekable, read-only snapshot without needing access to the live session. */
internal fun Context.stageExports(files: FileStore, items: List<Entry>, progress: Progress): List<Entry> {
    if (!DownloadSpace(downloadSize(items), cacheDir.usableSpace).sufficient) {
        throw StorageError("本機空間不足，無法下載")
    }
    val cache = exports()
    val folder = cache.root.child(UUID.randomUUID().toString())
    cache.mkdir(folder)
    val targets = FileStore(listOf(cache))
    try {
        return items.mapIndexed { index, entry ->
            progress(entry.at, 0)
            val source = files[entry.at]
            if (entry.directory || source.stat(entry.at) != entry) throw StorageError("來源已變更，請重新選取")
            val parent = folder.child(index.toString())
            cache.mkdir(parent)
            val at = parent.child(entry.name)
            var remaining = entry.size
            source.read(entry.at).use { input ->
                targets.importFile(at, input) { _, count ->
                    remaining -= count
                    if (remaining < 0) throw StorageError("來源大小已變更，請重新選取")
                    progress(entry.at, count)
                }
            }
            if (cache.stat(at)?.size != entry.size) throw StorageError("下載的檔案大小不符")
            entry.copy(at = at)
        }
    } catch (e: Exception) {
        cache.resolve(folder).deleteRecursively()
        throw e
    }
}

internal fun Context.readUri(item: Entry): Uri = Uri.Builder().scheme("content").authority("$packageName.files")
    .appendPath(item.at.source).appendPath(item.at.path).build()

fun Context.sendFiles(items: List<Entry>, share: Boolean) {
    val uris = ArrayList(items.map { readUri(it) })
    val type = items.map { mime(it.name) }.distinct().singleOrNull() ?: "*/*"
    val intent = when {
        !share -> Intent(Intent.ACTION_VIEW).setDataAndType(uris.first(), type)
        items.size == 1 -> Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uris.first())
        else -> Intent(Intent.ACTION_SEND_MULTIPLE).setType(type).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    }
    intent.clipData = ClipData.newRawUri(null, uris.first()).apply {
        uris.drop(1).forEach { addItem(ClipData.Item(it)) }
    }
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching {
        startActivity(if (share) Intent.createChooser(intent, "分享檔案") else intent)
    }.onFailure { Toast.makeText(this, "無法開啟，請確認已安裝支援此類型的應用程式", Toast.LENGTH_LONG).show() }
}

/** Only individual, explicitly granted content URIs can be read by other apps. */
class SharedFiles : ContentProvider() {
    override fun onCreate() = true
    private fun resolve(uri: Uri): File {
        val parts = uri.pathSegments
        if (parts.size != 2) throw FileNotFoundException()
        val source = if (parts.first() == EXPORTS) context!!.exports() else
            context!!.mountedStorage().find { it.id == parts.first() } ?: throw FileNotFoundException()
        return source.resolve(Location(source.id, parts.last())).takeIf(File::isFile) ?: throw FileNotFoundException()
    }

    override fun getType(uri: Uri) = mime(StreamFiles.find(uri)?.entry?.name ?: resolve(uri).name)
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException()
        StreamFiles.find(uri)?.let { return StreamFiles.open(context!!, it) }
        return ParcelFileDescriptor.open(resolve(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): MatrixCursor {
        val remote = StreamFiles.find(uri)?.entry
        val (name, size) = if (remote != null) remote.name to remote.size
            else resolve(uri).let { it.name to it.length() }
        val values = mapOf(OpenableColumns.DISPLAY_NAME to name, OpenableColumns.SIZE to size)
        val columns = projection?.filter { it in values } ?: values.keys.toList()
        return MatrixCursor(columns.toTypedArray()).apply { addRow(columns.map { values[it] }) }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
