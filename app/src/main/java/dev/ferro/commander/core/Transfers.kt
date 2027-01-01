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
        if (items.any { files.contains(it, folder) }) throw StorageError(ErrorCode.DESTINATION_INSIDE_SOURCE)
        val plan = (files[folder] as? LocalStorage)?.let { LocalPlan(it) }
        sources = items
        for (item in items) {
            val source = files[item].stat(item) ?: throw StorageError(ErrorCode.SOURCE_MISSING)
            send(source, folder.child(item.name), move, plan = plan)
        }
        plan?.publish()
    }

    /** Resolve conflicts before reserving space. Skipped inputs cost nothing. */
    private class LocalPlan(val volume: LocalStorage) {
        private val budget = ListingBudget()
        private var total = 0L
        private val actions = mutableListOf<suspend () -> Unit>()

        fun add(at: Location, bytes: Long, action: suspend () -> Unit) {
            budget.charge(at)
            if (bytes < 0 || bytes > Long.MAX_VALUE - total) throw StorageError(ErrorCode.TOTAL_SIZE_TOO_LARGE)
            total += bytes
            actions.add(action)
        }

        suspend fun publish() {
            if (total > 0) volume.requireSpace(total)
            actions.forEach { it() }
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
                    if (!canReplace) throw StorageError(ErrorCode.CANNOT_REPLACE_SAME_OR_TYPE)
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

    private suspend fun send(source: Entry, destination: Location, move: Boolean, merge: Boolean = true,
                             depth: Int = 1, plan: LocalPlan? = null, agreed: Target? = null) {
        if (depth > MAX_DEPTH) throw StorageError(ErrorCode.FOLDER_TOO_DEEP)
        val target = agreed ?: choose(source, destination, merge) ?: return
        val from = files[source.at]
        if (from.stat(source.at) != source) throw StorageError(ErrorCode.SOURCE_CHANGED_STOPPED)
        when {
            source.directory && target.existing != null -> {
                val before = skipped
                val children = buildList {
                    from.scan(source.at) {
                        progress(it.at, 0)
                        merged.charge(it.at)
                        add(it)
                    }
                }
                for (child in children) send(child, target.at.child(child.name), move, depth = depth + 1, plan = plan)
                // Only remove an empty source folder. Skipped and newly added children must survive.
                if (move && before == skipped) {
                    fun removeEmpty() {
                        progress(source.at, 0)
                        if (from.list(source.at).isEmpty()) from.delete(source.at)
                    }
                    if (plan == null) removeEmpty() else plan.add(target.at, 0) { removeEmpty() }
                }
            }
            plan != null -> {
                val bytes = when {
                    move && from === plan.volume -> 0L
                    source.directory -> downloadSize(files.tree(source, progress))
                    else -> source.size
                }
                plan.add(target.at, bytes) {
                    // A preceding import or rename can introduce a new conflict.
                    send(source, target.at, move, merge, depth, agreed = target.takeIf { it.existing != null })
                }
            }
            target.existing == null -> files.transferNew(source.at, target.at, move, progress)
            move && from is LocalStorage && from === files[target.at] -> {
                // A same-volume rename replaces atomically without staging another copy.
                progress(source.at, 0)
                if (from.stat(source.at) != source || from.stat(target.at) != target.existing) {
                    throw StorageError(ErrorCode.SOURCE_OR_DEST_CHANGED)
                }
                from.replace(source.at, target.at)
            }
            else -> {
                replace(target.existing) { temp ->
                    files.transferNew(source.at, temp, move = false, progress)
                    if (from.stat(source.at) != source) throw StorageError(ErrorCode.SOURCE_CHANGED_KEPT)
                }
                if (move) {
                    progress(source.at, 0)
                    if (from.stat(source.at) != source) throw StorageError(ErrorCode.SOURCE_CHANGED_KEPT)
                    from.delete(source.at)
                }
            }
        }
    }

    suspend fun importFiles(items: List<Entry>, folder: Location, open: (Int) -> java.io.InputStream) {
        val plan = (files[folder] as? LocalStorage)?.let { LocalPlan(it) }
        items.forEachIndexed { index, source ->
            val target = choose(source, folder.child(source.name), merge = false) ?: return@forEachIndexed
            val size = source.size.coerceAtLeast(0)
            suspend fun publish() {
                val current = if (target.existing != null) target
                    else choose(source, target.at, merge = false) ?: return
                files[current.at].requireSpace(size)
                fun write(at: Location) {
                    open(index).use { files.importFile(at, it, source.size, progress) }
                }
                if (current.existing == null) write(current.at) else replace(current.existing, ::write)
            }
            if (plan == null) publish() else plan.add(target.at, size) { publish() }
        }
        plan?.publish()
    }

    /** Stage generated output on collision so the dialog can show its actual size. */
    suspend fun generate(destination: Location, inputs: List<Location>, writer: (Location) -> Unit) {
        val volume = files[destination]
        if (volume.stat(destination) == null) return writer(destination)
        sources = inputs
        files.withOutput(destination) { temp ->
            writer(temp)
            val meta = volume.stat(temp) ?: throw StorageError(ErrorCode.TEMP_FILE_NOT_FOUND)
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
        if (volume.stat(existing.at) != existing) throw StorageError(ErrorCode.DEST_CHANGED_STOPPED)
        volume.replace(temp, existing.at)
    }
}
