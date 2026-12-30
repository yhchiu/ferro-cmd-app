package dev.ferro.commander.core

enum class SelectionScope(val label: String) { Both("兩者"), Files("檔案"), Folders("資料夾") }
enum class SelectionAction { Select, Remove, Invert }

class NameFilter(pattern: String, private val scope: SelectionScope) {
    private val parts = pattern.split('*')

    fun matches(item: Entry): Boolean {
        if (scope == SelectionScope.Files && item.directory || scope == SelectionScope.Folders && !item.directory) {
            return false
        }
        val name = item.name
        if (parts.size == 1) return name.contains(parts.first(), ignoreCase = true)
        // Match each literal once, reserving the suffix. Other punctuation is literal.
        if (!name.startsWith(parts.first(), true) || !name.endsWith(parts.last(), true)) return false
        var from = parts.first().length
        for (index in 1 until parts.lastIndex) {
            val piece = parts[index]
            val start = name.indexOf(piece, from, ignoreCase = true)
            if (start < 0) return false
            from = start + piece.length
        }
        return from <= name.length - parts.last().length
    }
}

fun applySelection(current: Set<Location>, matches: Set<Location>, action: SelectionAction) = when (action) {
    SelectionAction.Select -> current + matches
    SelectionAction.Remove -> current - matches
    SelectionAction.Invert -> (current - matches) + (matches - current)
}

fun recentPatterns(pattern: String, history: List<String>) =
    (listOf(pattern) + history.filterNot { it == pattern }).take(20)
