package dev.ferro.commander.core

import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException

/** Wildcard alternatives are tried together so substitutions cannot match their own output. */
internal class RenameReplacement(private val rules: RenameRules) {
    private val templates = rules.replacement.split('|')
    private val groups = mutableListOf<Int>()
    private val pattern: Pattern? = when {
        rules.find.isEmpty() -> null
        rules.regex -> compile(rules.find)
        else -> {
            var group = 1
            val alternatives = rules.find.split('|').map { term ->
                if (term.isEmpty()) throw StorageError(ErrorCode.RENAME_EMPTY_SEARCH_TERM)
                groups += group++
                buildString {
                    append('(')
                    term.forEach { c ->
                        when (c) {
                            '*' -> { append("(.*)"); group++ }
                            '?' -> { append("(.)"); group++ }
                            else -> append(Pattern.quote(c.toString()))
                        }
                    }
                    append(')')
                }
            }
            groups += group
            compile(alternatives.joinToString("|"))
        }
    }

    private fun compile(expression: String): Pattern = try {
        Pattern.compile(expression, if (rules.matchCase) 0 else Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE)
    } catch (_: PatternSyntaxException) {
        throw StorageError(ErrorCode.RENAME_INVALID_REGEX)
    }

    fun apply(input: String): String {
        val matcher = pattern?.matcher(input) ?: return input
        val result = StringBuilder()
        var cursor = 0
        while (matcher.find()) {
            if (!rules.regex && matcher.start() == matcher.end() && cursor == input.length) break
            if (!rules.substitute) result.append(input, cursor, matcher.start())
            val branch = if (rules.regex) 0 else groups.indices.first { matcher.group(groups[it]) != null }
            val template = if (rules.regex) rules.replacement else templates.getOrNull(branch).orEmpty()
            var wildcard = 1
            var i = 0
            while (i < template.length) {
                val c = template[i++]
                when {
                    c == '$' && i < template.length && template[i].isDigit() -> {
                        val start = i
                        while (i < template.length && template[i].isDigit()) i++
                        val number = template.substring(start, i).toIntOrNull() ?: throw StorageError(ErrorCode.RENAME_INVALID_GROUP_NUMBER)
                        val group = if (rules.regex) number else groups[branch] + number
                        if (group !in 0..matcher.groupCount() || (!rules.regex && group >= groups[branch + 1])) {
                            throw StorageError(ErrorCode.RENAME_GROUP_NOT_FOUND)
                        }
                        result.append(matcher.group(group).orEmpty())
                    }
                    !rules.regex && c in "*?" -> {
                        val group = groups[branch] + wildcard++
                        if (group < groups[branch + 1]) result.append(matcher.group(group).orEmpty())
                        else result.append(c)
                    }
                    c == '\\' && i < template.length -> result.append(template[i++])
                    else -> result.append(c)
                }
                if (result.length > 4096) throw StorageError(ErrorCode.RENAME_REPLACEMENT_TOO_LONG)
            }
            if (rules.substitute) return result.toString()
            cursor = matcher.end()
            if (rules.firstOnly) break
        }
        return result.append(input, cursor, input.length).toString()
    }
}
