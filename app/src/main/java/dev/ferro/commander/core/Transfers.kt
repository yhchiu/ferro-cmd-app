package dev.ferro.commander.core

import java.util.concurrent.CancellationException

data class Conflict(val incoming: Entry, val existing: Entry, val canReplace: Boolean)

sealed interface Decision {
    data object Skip : Decision
    data object SkipAll : Decision
    data class Rename(val name: String) : Decision
    data object Replace : Decision
    data object ReplaceAll : Decision
    data object ReplaceOlder : Decision
    data object Cancel : Decision
}

typealias ResolveConflict = suspend (Conflict) -> Decision

/** Conflict choices live only for the duration of one paste or import. */
class TransferBatch(
    private val files: FileStore,
    private val resolve: ResolveConflict,
    private val progress: Progress = { _, _ -> },
) {
    private val merged = ListingBudget()
    private var policy: Decision? = null
    private var sources = emptyList<Location>()
    var skipped = 0
        private set

    suspend fun transfer(items: List<Location>, folder: Location, move: Boolean) {
        files.validateTransfer(items, folder, move)
        if (items.any { files.contains(it, folder) }) throw StorageError("目的地不可位於來源資料夾內")
        files.preflight(items, folder, move, progress)
        sources = items
        for (item in items) {
            val source = files[item].stat(item) ?: throw StorageError("來源已不存在")
            send(source, folder.child(item.name), move)
        }
    }

    private data class Target(val at: Location, val existing: Entry? = null)

    suspend fun rename(item: Entry, name: String) {
        if (item.name == name) return
        sources = listOf(item.at)
        send(item, item.at.parent!!.child(name), move = true, merge = false)
    }

    private suspend fun choose(source: Entry, initial: Location, merge: Boolean): Target? {
        var at = initial
        while (true) {
            progress(source.at, 0)
            val storage = files[at]
            val existing = storage.stat(at) ?: return Target(at)
            val protectedPath = sources.any { files.contains(it, at) || (files[it] as? ArchiveStorage)?.backedBy(at) == true } ||
                (source.at.source == at.source && storage.sameItem(source.at, at))
            if (merge && !protectedPath && existing.directory && source.directory && !files.contains(at, source.at)) {
                return Target(at, existing)
            }
            val canReplace = !protectedPath && !source.directory && !existing.directory && storage.supportsReplace
            val answer = policy?.takeIf { it == Decision.SkipAll || canReplace }
                ?: resolve(Conflict(source, existing, canReplace))
            when (answer) {
                Decision.Cancel -> throw CancellationException()
                is Decision.Rename -> {
                    at = initial.parent!!.child(answer.name)
                    continue
                }
                Decision.Skip, Decision.SkipAll -> if (answer == Decision.SkipAll) policy = answer
                Decision.Replace, Decision.ReplaceAll, Decision.ReplaceOlder -> {
                    if (!canReplace) throw StorageError("無法覆寫相同項目或不同類型的項目")
                    if (answer != Decision.Replace) policy = answer
                    if (answer != Decision.ReplaceOlder ||
                        (existing.modified > 0 && source.modified > existing.modified)) {
                        return Target(at, existing)
                    }
                }
            }
            skipped++
            return null
        }
    }

    private suspend fun send(source: Entry, destination: Location, move: Boolean, merge: Boolean = true, depth: Int = 1) {
        if (depth > MAX_DEPTH) throw StorageError("資料夾層級過深")
        val target = choose(source, destination, merge) ?: return
        val from = files[source.at]
        if (from.stat(source.at) != source) throw StorageError("來源已變更，已停止傳輸")
        when {
            target.existing == null -> files.transferNew(source.at, target.at, move, progress)
            source.directory -> {
                val before = skipped
                val children = buildList {
                    from.scan(source.at) {
                        progress(it.at, 0)
                        merged.charge(it.at)
                        add(it)
                    }
                }
                for (child in children) send(child, target.at.child(child.name), move, depth = depth + 1)
                // Only remove an empty source folder. Skipped and newly added children must survive.
                if (move && before == skipped) {
                    progress(source.at, 0)
                    if (from.list(source.at).isEmpty()) from.delete(source.at)
                }
            }
            else -> {
                replace(target.existing) { temp ->
                    files.transferNew(source.at, temp, move = false, progress)
                    if (from.stat(source.at) != source) throw StorageError("來源已變更，已保留原始檔案")
                }
                if (move) {
                    progress(source.at, 0)
                    if (from.stat(source.at) != source) throw StorageError("來源已變更，已保留原始檔案")
                    from.delete(source.at)
                }
            }
        }
    }

    suspend fun importFiles(items: List<Entry>, folder: Location, open: (Int) -> java.io.InputStream) {
        files[folder].requireSpace(downloadSize(items.filter { it.size >= 0 }))
        items.forEachIndexed { index, source ->
            write(source, folder.child(source.name)) { target ->
                open(index).use { files.importFile(target, it, source.size, progress) }
            }
        }
    }

    /** The writer must create an exclusive new file and clean up on write failure. */
    suspend fun write(source: Entry, destination: Location, writer: (Location) -> Unit) {
        val target = choose(source, destination, merge = false) ?: return
        files[target.at].requireSpace(source.size.coerceAtLeast(0))
        if (target.existing == null) writer(target.at) else replace(target.existing, writer)
    }

    /** Stage generated output on collision so the dialog can show its actual size. */
    suspend fun generate(destination: Location, inputs: List<Location>, writer: (Location) -> Unit) {
        val volume = files[destination]
        if (volume.stat(destination) == null) return writer(destination)
        sources = inputs
        files.withOutput(destination) { temp ->
            writer(temp)
            val meta = volume.stat(temp) ?: throw StorageError("找不到暫存檔")
            val source = meta.copy(at = Location("generated").child(destination.name))
            val target = choose(source, destination, merge = false) ?: return
            if (target.existing != null) commit(temp, target.existing)
            else files.transferNew(temp, target.at, move = true, progress)
        }
    }

    private fun replace(existing: Entry, writer: (Location) -> Unit) {
        files.withOutput(existing.at) { temp ->
            writer(temp)
            commit(temp, existing)
        }
    }

    private fun commit(temp: Location, existing: Entry) {
        val volume = files[existing.at]
        progress(existing.at, 0)
        if (volume.stat(existing.at) != existing) throw StorageError("目的檔案已變更，已停止覆寫")
        volume.replace(temp, existing.at)
    }
}
