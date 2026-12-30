package dev.ferro.commander.core

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class ListFormat(val label: String) { Simple("簡潔"), Detailed("詳細") }

/** Stream entries in their visible order, including selected folders as individual rows. */
fun FileStore.writeFileList(
    entries: List<Entry>,
    target: Location,
    format: ListFormat,
    progress: Progress = { _, _ -> },
    zone: ZoneId = ZoneId.systemDefault(),
) {
    if (entries.isEmpty()) throw StorageError("請選取至少一個項目")
    val dates = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(zone)
    writeNew(target) { stream ->
        val writer = stream.bufferedWriter(Charsets.UTF_8)
        for (entry in entries) {
            progress(entry.at, 0)
            val name = if (format == ListFormat.Simple) entry.name else entry.at.path
            writer.write(name)
            if (entry.directory) writer.write("/")
            if (format == ListFormat.Detailed) {
                val size = if (entry.directory || entry.size < 0) "-" else "${entry.size} B"
                val time = if (entry.modified > 0) dates.format(Instant.ofEpochMilli(entry.modified)) else "-"
                writer.write("\t$size\t$time")
            }
            writer.write("\n")
        }
        writer.flush()
    }
}
