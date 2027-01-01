package dev.ferro.commander.core


data class RenameRow(val source: Entry, val target: Location, val error: ErrorDetail? = null) {
    val changed get() = target != source.at
    val displayName get() = if (source.at.parent == target.parent) target.name else target.path
}

data class RenameUndo(val rows: List<RenameRow>, val created: List<Location>)

fun FileStore.previewRename(
    entries: List<Entry>,
    formatter: RenameFormatter,
    checkpoint: () -> Unit = {},
): List<RenameRow> {
    validateSelection(entries.map { it.at })
    val rows = entries.mapIndexed { index, entry ->
        checkpoint()
        try {
            RenameRow(entry, formatter.target(entry, index))
        } catch (e: StorageError) {
            RenameRow(entry, entry.at, e.detail)
        }
    }
    return checkNames(rows, checkpoint)
}

private fun FileStore.checkNames(rows: List<RenameRow>, checkpoint: () -> Unit): List<RenameRow> {
    val originals = rows.mapTo(hashSetOf()) { it.source.at }
    val counts = rows.groupingBy { it.target }.eachCount()
    val parents = hashMapOf<Location, Entry?>()
    return rows.map { row ->
        checkpoint()
        val source = row.source.at
        val target = row.target
        val storage = get(source)
        val issue = when {
            row.error != null -> row.error
            source.source != target.source || target.root -> ErrorDetail(ErrorCode.RENAME_CANNOT_MOVE_TARGET)
            !storage.supportsMove -> ErrorDetail(ErrorCode.RENAME_UNSUPPORTED)
            counts.getValue(target) > 1 -> ErrorDetail(ErrorCode.RENAME_DUPLICATE_TARGET)
            storage.stat(source) != row.source -> ErrorDetail(ErrorCode.SOURCE_CHANGED_RESELECT)
            !row.changed -> null
            target !in originals && storage.stat(target) != null && !storage.sameItem(source, target) ->
                ErrorDetail(ErrorCode.RENAME_TARGET_EXISTS)
            else -> {
                val invalid = generateSequence(target.parent) { it.parent }.any { parent ->
                    parent in originals || parent in counts ||
                        parents.getOrPut(parent) { storage.stat(parent) }?.directory == false
                }
                if (invalid) ErrorDetail(ErrorCode.RENAME_PATH_CONFLICT) else null
            }
        }
        row.copy(error = issue)
    }
}

/** Stage in each original parent to support swaps, cycles and case-only renames. */
fun FileStore.batchRename(rows: List<RenameRow>, progress: Progress = { _, _ -> }): RenameUndo {
    validateSelection(rows.map { it.source.at })
    val checked = checkNames(rows) { progress(rows.first().source.at, 0) }
    checked.firstOrNull { it.error != null }?.let {
        throw StorageError(ErrorCode.RENAME_ITEM_FAILED, it.source.name, it.error!!)
    }
    val changes = checked.filter { it.changed }
    if (changes.isEmpty()) throw StorageError(ErrorCode.RENAME_NOTHING_TO_DO)
    val tracked = mutableListOf<Location>()
    val reverse = mutableListOf<() -> Unit>()
    val created = mutableListOf<Location>()
    fun move(from: Location, to: Location) {
        requireNew(to)
        get(from).move(from, to)
        reverse.add {
            requireNew(from)
            get(to).move(to, from)
        }
    }

    try {
        val staged = changes.map { row ->
            val from = row.source.at
            progress(from, 0)
            if (get(from).stat(from) != row.source) throw StorageError(ErrorCode.SOURCE_CHANGED)
            val temp = (journal?.begin(from, row.source) ?: pendingFile(from, row.source)).temp
            tracked.add(temp)
            move(from, temp)
            temp
        }
        val undo = changes.mapIndexed { index, row ->
            val target = row.target
            progress(row.source.at, 0)
            val storage = get(target)
            val missing = generateSequence(target.parent) { it.parent }
                .takeWhile { !it.root && storage.stat(it) == null }.toList()
            for (dir in missing.asReversed()) {
                storage.mkdir(dir)
                created.add(dir)
                reverse.add { storage.delete(dir) }
            }
            move(staged[index], target)
            val after = storage.stat(target) ?: throw StorageError(ErrorCode.RENAME_VERIFY_FAILED)
            RenameRow(after, row.source.at)
        }
        return RenameUndo(undo.asReversed(), created)
    } catch (e: Exception) {
        var complete = true
        for (restore in reverse.asReversed()) {
            runCatching(restore).onFailure { complete = false }
        }
        if (!complete) throw StorageError(ErrorCode.RENAME_ROLLBACK_INCOMPLETE)
        throw e
    } finally {
        if (journal != null) for (temp in tracked) runCatching {
            if (get(temp).stat(temp) == null) journal?.forget(temp)
        }
    }
}

fun FileStore.undoRename(undo: RenameUndo, progress: Progress = { _, _ -> }) {
    batchRename(undo.rows, progress)
    // Never remove a directory that has acquired new contents since the rename.
    for (folder in undo.created.asReversed()) {
        runCatching { if (get(folder).list(folder).isEmpty()) get(folder).delete(folder) }
    }
}
