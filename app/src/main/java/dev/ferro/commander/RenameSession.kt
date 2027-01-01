package dev.ferro.commander

import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.core.content.edit
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import dev.ferro.commander.core.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class RenameSession(initial: List<Entry>) {
    val opened = System.currentTimeMillis()
    private var settings by mutableStateOf(RenameRules())
    var rules: RenameRules
        get() = settings
        set(value) {
            if (settings != value) {
                invalidate()
                settings = value
            }
        }
    var entries by mutableStateOf(initial)
        private set
    var preview by mutableStateOf<List<RenameRow>>(emptyList())
        private set
    var error by mutableStateOf<UiText?>(null)
        private set
    var pending by mutableStateOf(true)
        private set
    var revision by mutableLongStateOf(0L)
        private set
    private val exifDates = mutableMapOf<Location, Long?>()

    private fun invalidate() {
        pending = true
        preview = emptyList()
        error = null
        revision++
    }

    fun move(from: Int, to: Int) {
        if (from != to && from in entries.indices && to in entries.indices) {
            invalidate()
            entries = entries.toMutableList().apply { add(to, removeAt(from)) }
        }
    }

    suspend fun refresh(files: FileStore) {
        val snapshot = entries
        val snapshotRules = rules
        val requested = revision
        val changed = System.currentTimeMillis()
        pending = true
        error = null
        try {
            delay(125)
            val result = withContext(Dispatchers.IO) {
                val formatter = RenameFormatter(snapshotRules, snapshot.size, opened, changed, exif = { item ->
                    synchronized(exifDates) {
                        if (item.at !in exifDates) exifDates[item.at] = files.readExifDate(item)
                        exifDates[item.at]
                    }
                })
                files.previewRename(snapshot, formatter) { ensureActive() }
            }
            if (revision != requested) return
            preview = result
            error = preview.firstOrNull { it.error != null }?.error?.toUiText()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            preview = emptyList()
            error = describeUiText(e)
        }
        if (revision == requested) pending = false
    }
}

/** The platform resolves the HEIF item location within the same bounded prefix. */
private fun containerExif(data: ByteArray, length: Int): IntRange? {
    return MediaMetadataRetriever().use { reader ->
        reader.setDataSource(object : MediaDataSource() {
            override fun close() {}
            override fun getSize() = length.toLong()
            override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                if (position !in 0 until length.toLong()) return -1
                val n = minOf(size, length - position.toInt())
                data.copyInto(buffer, offset, position.toInt(), position.toInt() + n)
                return n
            }
        })
        val start = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_EXIF_OFFSET)?.toIntOrNull()
            ?: return null
        val n = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_EXIF_LENGTH)?.toIntOrNull()
            ?: return null
        if (start !in 0 until length || n !in 8..length - start) return null
        start until start + n
    }
}

internal fun java.io.InputStream.boundedExif(size: Long): PhotoFields? =
    exifSegment(size, ::containerExif)?.let(::photoFields)

private fun FileStore.readExifDate(item: Entry): Long? {
    if (item.directory) return null
    return runCatching {
        get(item.at).read(item.at).use {
            val text = it.boundedExif(item.size)?.date ?: return null
            LocalDateTime.parse(text, DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss"))
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }
    }.getOrNull()
}

private fun RenameRules.json() = JSONObject()
    .put("name", name).put("extension", extension).put("find", find).put("replacement", replacement)
    .put("matchCase", matchCase).put("firstOnly", firstOnly).put("includeExtension", includeExtension)
    .put("regex", regex).put("substitute", substitute).put("start", start).put("step", step)
    .put("width", width).put("repeat", repeat)

private fun JSONObject.rules() = RenameRules(
    name = getString("name"), extension = getString("extension"), find = getString("find"),
    replacement = getString("replacement"), matchCase = getBoolean("matchCase"),
    firstOnly = getBoolean("firstOnly"), includeExtension = getBoolean("includeExtension"),
    regex = getBoolean("regex"), substitute = getBoolean("substitute"),
    start = getString("start"), step = getString("step"), width = getString("width"), repeat = getString("repeat")
)

class RenameLibrary(private val prefs: SharedPreferences) {
    var presets by mutableStateOf(readObject("presets").let { json ->
        json.keys().asSequence().associateWith { json.getJSONObject(it).rules() }
    })
        private set
    var history by mutableStateOf(JSONArray(prefs.getString("history", "[]")).let { array ->
        List(array.length()) { array.getJSONObject(it).rules() }
    })
        private set
    var canUndo by mutableStateOf(prefs.contains("undo"))
        private set

    private fun readObject(key: String) = JSONObject(prefs.getString(key, "{}")!!)

    fun preset(name: String, rules: RenameRules?) {
        presets = if (rules == null) presets - name else presets + (name to rules)
        val saved = JSONObject()
        presets.forEach { (label, settings) -> saved.put(label, settings.json()) }
        prefs.edit { putString("presets", saved.toString()) }
    }

    fun record(settings: RenameRules, undo: RenameUndo) {
        history = (listOf(settings) + history.filterNot { it == settings }).take(20)
        val rows = JSONArray()
        undo.rows.forEach { row ->
            val entry = row.source
            rows.put(JSONArray().put(entry.at.source).put(entry.at.path).put(entry.directory)
                .put(entry.size).put(entry.modified).put(row.target.path))
        }
        val dirs = JSONArray()
        undo.created.forEach { dirs.put(JSONArray().put(it.source).put(it.path)) }
        prefs.edit {
            putString("history", JSONArray(history.map { it.json() }).toString())
            putString("undo", JSONObject().put("rows", rows).put("dirs", dirs).toString())
        }
        canUndo = true
    }

    fun previous(): RenameUndo {
        val data = readObject("undo")
        val rows = data.getJSONArray("rows")
        val dirs = data.getJSONArray("dirs")
        return RenameUndo(
            List(rows.length()) { i ->
                val row = rows.getJSONArray(i)
                val path = Location(row.getString(0), row.getString(1))
                val source = Entry(path, row.getBoolean(2), row.getLong(3), row.getLong(4))
                RenameRow(source, path.copy(path = row.getString(5)))
            },
            List(dirs.length()) { i ->
                val dir = dirs.getJSONArray(i)
                Location(dir.getString(0), dir.getString(1))
            }
        )
    }

    fun clearUndo() {
        prefs.edit { remove("undo") }
        canUndo = false
    }
}
