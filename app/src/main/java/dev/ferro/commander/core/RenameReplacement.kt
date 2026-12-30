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
                if (term.isEmpty()) throw StorageError("搜尋條件不可空白")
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
        throw StorageError("正規表示式無效")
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
                        val number = template.substring(start, i).toIntOrNull() ?: throw StorageError("群組編號無效")
                        val group = if (rules.regex) number else groups[branch] + number
                        if (group !in 0..matcher.groupCount() || (!rules.regex && group >= groups[branch + 1])) {
                            throw StorageError("找不到指定的群組")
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
                if (result.length > 4096) throw StorageError("取代結果太長")
            }
            if (rules.substitute) return result.toString()
            cursor = matcher.end()
            if (rules.firstOnly) break
        }
        return result.append(input, cursor, input.length).toString()
    }
}
