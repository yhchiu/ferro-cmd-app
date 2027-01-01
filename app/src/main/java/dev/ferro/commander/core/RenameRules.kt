package dev.ferro.commander.core

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.random.Random

data class RenameRules(
    val name: String = "[N]",
    val extension: String = "[E]",
    val find: String = "",
    val replacement: String = "",
    val matchCase: Boolean = false,
    val firstOnly: Boolean = false,
    val includeExtension: Boolean = false,
    val regex: Boolean = false,
    val substitute: Boolean = false,
    val start: String = "1",
    val step: String = "1",
    val width: String = "1",
    val repeat: String = "1",
)

class RenameFormatter(
    private val rules: RenameRules,
    private val count: Int,
    private val opened: Long,
    private val changed: Long,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val locale: Locale = Locale.getDefault(),
    private val exif: (Entry) -> Long? = { null },
    private val environment: (String) -> String? = System::getenv,
) {
    private val replace = RenameReplacement(rules)

    fun target(entry: Entry, index: Int): Location {
        val parent = entry.at.parent ?: throw StorageError(ErrorCode.CANNOT_RENAME_ROOT)
        val dot = entry.name.lastIndexOf('.').takeIf { !entry.directory && it > 0 && it < entry.name.lastIndex }
        val base = dot?.let { entry.name.take(it) } ?: entry.name
        val ext = dot?.let { entry.name.drop(it + 1) }.orEmpty()
        var time = entry.modified
        var mode = 'n'

        fun field(token: String): String {
            if (token.isEmpty()) throw StorageError(ErrorCode.RENAME_EMPTY_TOKEN)
            val param = token.drop(1)
            return when (token.first()) {
                'N' -> slice(base, param)
                'E' -> slice(ext, param)
                'A' -> slice(entry.name, param)
                'P' -> slice(parent.name, param)
                'G' -> slice(parent.parent?.name.orEmpty(), param)
                'S' -> if (param.isEmpty()) entry.size.toString() else invalid(token)
                'C' -> counter(param, index)
                'T' -> {
                    time = when (param) {
                        "1" -> entry.modified
                        "2" -> opened
                        "3" -> changed
                        "4" -> exif(entry) ?: throw StorageError(ErrorCode.RENAME_EXIF_UNAVAILABLE)
                        else -> invalid(token)
                    }
                    ""
                }
                'U', 'L', 'F', 'f', 'n' -> {
                    if (param.isNotEmpty()) invalid(token)
                    mode = token.first()
                    ""
                }
                'R' -> {
                    val digits = if (param.isEmpty()) Random.nextInt(1, 7) else param.toIntOrNull()
                    if (digits == null || digits !in 1..9) invalid(token)
                    buildString { repeat(digits) { append(Random.nextInt(if (it == 0) 1 else 0, 10)) } }
                }
                '%' -> {
                    val end = token.indexOf('%', 1)
                    if (end < 2) invalid(token)
                    slice(environment(token.substring(1, end)).orEmpty(), token.substring(end + 1))
                }
                in '0'..'9', '-', ' ' -> slice(entry.at.path, token)
                else -> {
                    if (time <= 0) throw StorageError(ErrorCode.RENAME_DATE_UNAVAILABLE)
                    date(token, Instant.ofEpochMilli(time).atZone(zone))
                }
            }
        }

        fun expand(mask: String): String = buildString {
            var i = 0
            while (i < mask.length) {
                val text = when {
                    mask.startsWith("[[]", i) -> { i += 3; "[" }
                    mask.startsWith("[]]", i) -> { i += 3; "]" }
                    mask[i] == '[' -> {
                        val end = mask.indexOf(']', i + 1)
                        if (end < 0) throw StorageError(ErrorCode.RENAME_MISSING_BRACKET)
                        val token = mask.substring(i + 1, end)
                        i = end + 1
                        field(token)
                    }
                    else -> {
                        val next = mask.indexOf('[', i).let { if (it < 0) mask.length else it }
                        mask.substring(i, next).also { i = next }
                    }
                }
                append(convert(text, mode))
                if (length > 4096) throw StorageError(ErrorCode.RENAME_PATH_TOO_LONG)
            }
        }

        val stem = expand(rules.name)
        val suffix = expand(rules.extension)
        val ending = if (suffix.isEmpty()) "" else ".$suffix"
        val path = if (rules.includeExtension) replace.apply(stem + ending) else replace.apply(stem) + ending
        if (path.length > 4096) throw StorageError(ErrorCode.RENAME_PATH_TOO_LONG)
        val parts = path.split('/')
        if (parts.size > 64) throw StorageError(ErrorCode.RENAME_TOO_MANY_FOLDERS)
        return parts.fold(parent) { folder, name ->
            if (name.toByteArray().size > 255) throw StorageError(ErrorCode.RENAME_NAME_TOO_LONG)
            folder.child(name)
        }
    }

    private fun counter(param: String, index: Int): String {
        val match = counterPattern.matchEntire(param) ?: invalid("C$param")
        val (_, initial, delta, interval, width) = match.groupValues
        val start = initial.ifEmpty { rules.start }
        val step = delta.ifEmpty { rules.step }.toIntOrNull() ?: throw StorageError(ErrorCode.RENAME_STEP_INVALID)
        val repeat = interval.ifEmpty { rules.repeat }.toIntOrNull()?.takeIf { it > 0 }
            ?: throw StorageError(ErrorCode.RENAME_REPEAT_INVALID)
        val offset = step.toLong() * (index / repeat)
        if (start.length in 1..8 && start.all { it in 'a'..'z' || it in 'A'..'Z' }) {
            var value = start.lowercase().fold(0L) { n, c -> n * 26 + (c - 'a' + 1) } + offset
            if (value <= 0) throw StorageError(ErrorCode.RENAME_LETTER_COUNTER_RANGE)
            val first = if (start.first().isUpperCase()) 'A' else 'a'
            return buildString {
                while (value > 0) {
                    value--
                    append(first + (value % 26).toInt())
                    value /= 26
                }
            }.reversed()
        }
        val number = start.toIntOrNull() ?: throw StorageError(ErrorCode.RENAME_START_INVALID)
        val value = number + offset
        val digits = when (val w = width.ifEmpty { rules.width }) {
            "a" -> maxOf(number.toString().removePrefix("-").length,
                (number + step.toLong() * ((count - 1) / repeat)).toString().removePrefix("-").length)
            else -> w.toIntOrNull()?.takeIf { it in 1..32 } ?: throw StorageError(ErrorCode.RENAME_WIDTH_INVALID)
        }
        return (if (value < 0) "-" else "") + value.toString().removePrefix("-").padStart(digits, '0')
    }

    private fun slice(value: String, range: String): String {
        if (range.isEmpty()) return value
        val m = rangePattern.matchEntire(range) ?: invalid(range)
        val (_, pad, first, separator, last) = m.groupValues
        val size = value.codePointCount(0, value.length)
        fun number(text: String) = text.toIntOrNull()?.takeIf { it != 0 && it in -4096..4096 } ?: invalid(range)
        val start = number(first)
        val from = if (start < 0) size + start else start - 1
        val to = when {
            separator == "" -> from + 1
            separator == "," -> from + number(last).also { if (it < 1) invalid(range) }
            last.isEmpty() -> size
            last.startsWith('-') || start < 0 -> size - number(last.removePrefix("-")) + 1
            else -> number(last)
        }
        if (to < from && last.isNotEmpty() && start > 0 && !last.startsWith("-")) invalid(range)
        val begin = from.coerceIn(0, size)
        val end = to.coerceIn(begin, size)
        val piece = value.substring(value.offsetByCodePoints(0, begin), value.offsetByCodePoints(0, end))
        val missing = (to - from - (end - begin)).coerceAtLeast(0)
        return if (pad.isEmpty()) piece else pad.repeat(missing) + piece
    }

    private fun convert(text: String, mode: Char) = when (mode) {
        'U' -> text.uppercase()
        'L' -> text.lowercase()
        'F', 'f' -> word.replace(text.lowercase()) { hit ->
            if (mode == 'f' && hit.range.first > 0 && hit.value in articles) hit.value
            else hit.value.replaceFirstChar { it.titlecase() }
        }
        else -> text
    }

    private fun date(token: String, time: ZonedDateTime): String {
        if (token == "i1") return if (time.hour < 12) "a" else "p"
        return buildString {
            for (char in token) {
                val value = when (char) {
                    'Y' -> time.year
                    'y' -> time.year % 100
                    'M' -> time.monthValue
                    'D' -> time.dayOfMonth
                    'h' -> time.hour
                    'H' -> (time.hour + 11) % 12 + 1
                    'm' -> time.minute
                    's' -> time.second
                    'i' -> if (time.hour < 12) "am" else "pm"
                    'd' -> DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(locale).format(time).replace('/', '-')
                    't' -> DateTimeFormatter.ofLocalizedTime(FormatStyle.MEDIUM).withLocale(locale).format(time).replace(':', '.')
                    else -> invalid(token)
                }
                append(value.toString().padStart(2, '0'))
            }
        }
    }

    private fun invalid(field: String): Nothing = throw StorageError(ErrorCode.RENAME_INVALID_TOKEN, field)

    companion object {
        private val counterPattern = Regex("""([a-zA-Z]+|\d+)?([+-]\d+)?(?:/(\d+))?(?::(\d+|a))?""")
        private val rangePattern = Regex("""([0 ]?)(-?\d+)(?:([,-])(-?\d*)?)?""")
        private val word = Regex("""\p{L}+""")
        private val articles = setOf("a", "an", "the", "in", "on", "at", "by", "of", "to", "for", "and", "or", "but")
    }
}
