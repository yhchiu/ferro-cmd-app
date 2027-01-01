package dev.ferro.commander.core

import java.util.Locale

/**
 * Pure-Kotlin JSON codec for CustomThemeSpec import and export.
 * Enforces schema version validation, bounded payload length, strict hex colors,
 * and forward-compatible ignoring of unknown fields.
 */
object ThemeJsonCodec {
    private const val MAX_JSON_CHARS = 256 * 1024

    fun encode(spec: CustomThemeSpec): String {
        val root = linkedMapOf<String, Any?>(
            "schemaVersion" to spec.schemaVersion,
            "id" to spec.id,
            "name" to spec.name,
            "basePreset" to spec.basePreset,
        )
        spec.light?.let { encodePalette(it) }?.takeIf { it.isNotEmpty() }?.let { root["light"] = it }
        spec.dark?.let { encodePalette(it) }?.takeIf { it.isNotEmpty() }?.let { root["dark"] = it }
        spec.oledBlack?.let { encodePalette(it) }?.takeIf { it.isNotEmpty() }?.let { root["oledBlack"] = it }
        spec.folder?.let { encodeFolder(it) }?.takeIf { it.isNotEmpty() }?.let { root["folder"] = it }
        spec.files?.let { encodeFiles(it) }?.takeIf { it.isNotEmpty() }?.let { root["files"] = it }
        spec.chrome?.let { encodeChrome(it) }?.takeIf { it.isNotEmpty() }?.let { root["chrome"] = it }
        return StringBuilder().also { writeJson(it, root, 0) }.toString()
    }

    fun decode(json: String): CustomThemeSpec {
        require(json.length <= MAX_JSON_CHARS) { "Theme JSON exceeds size limit" }
        val root = Parser(json).parseObject()
        val version = (root["schemaVersion"] as? Number)?.toInt()
            ?: throw IllegalArgumentException("Missing schemaVersion")
        require(version == CURRENT_THEME_SCHEMA_VERSION) { "Unsupported schemaVersion: $version" }
        val id = (root["id"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw IllegalArgumentException("Missing theme id")
        val name = (root["name"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw IllegalArgumentException("Missing theme name")
        val basePreset = (root["basePreset"] as? String)?.takeIf { ThemePreset.fromId(it) != null }
            ?: ThemePreset.FerroGreen.id
        return CustomThemeSpec(
            schemaVersion = version,
            id = id,
            name = name,
            basePreset = basePreset,
            light = optionalObject(root, "light")?.let(::decodePalette),
            dark = optionalObject(root, "dark")?.let(::decodePalette),
            oledBlack = optionalObject(root, "oledBlack")?.let(::decodePalette),
            folder = optionalObject(root, "folder")?.let(::decodeFolder),
            files = optionalObject(root, "files")?.let(::decodeFiles),
            chrome = optionalObject(root, "chrome")?.let(::decodeChrome),
        )
    }

    private fun encodePalette(p: PaletteColorOverrides): Map<String, Any?> = linkedMapOf<String, Any?>().apply {
        putColor("primary", p.primary)
        putColor("onPrimary", p.onPrimary)
        putColor("primaryContainer", p.primaryContainer)
        putColor("onPrimaryContainer", p.onPrimaryContainer)
        putColor("secondary", p.secondary)
        putColor("background", p.background)
        putColor("surface", p.surface)
        putColor("surfaceContainerLow", p.surfaceContainerLow)
        putColor("surfaceContainer", p.surfaceContainer)
        putColor("surfaceContainerHigh", p.surfaceContainerHigh)
        putColor("onSurface", p.onSurface)
        putColor("onSurfaceVariant", p.onSurfaceVariant)
        putColor("outlineVariant", p.outlineVariant)
        putColor("error", p.error)
    }

    private fun decodePalette(obj: Map<String, Any?>) = PaletteColorOverrides(
        primary = optColor(obj, "primary"),
        onPrimary = optColor(obj, "onPrimary"),
        primaryContainer = optColor(obj, "primaryContainer"),
        onPrimaryContainer = optColor(obj, "onPrimaryContainer"),
        secondary = optColor(obj, "secondary"),
        background = optColor(obj, "background"),
        surface = optColor(obj, "surface"),
        surfaceContainerLow = optColor(obj, "surfaceContainerLow"),
        surfaceContainer = optColor(obj, "surfaceContainer"),
        surfaceContainerHigh = optColor(obj, "surfaceContainerHigh"),
        onSurface = optColor(obj, "onSurface"),
        onSurfaceVariant = optColor(obj, "onSurfaceVariant"),
        outlineVariant = optColor(obj, "outlineVariant"),
        error = optColor(obj, "error"),
    )

    private fun encodeFolder(f: FolderColorOverrides): Map<String, Any?> = linkedMapOf<String, Any?>().apply {
        putColor("back", f.back)
        putColor("frontTop", f.frontTop)
        putColor("frontBottom", f.frontBottom)
        putColor("sheet", f.sheet)
        putColor("paperAccent", f.paperAccent)
    }

    private fun decodeFolder(obj: Map<String, Any?>) = FolderColorOverrides(
        back = optColor(obj, "back"),
        frontTop = optColor(obj, "frontTop"),
        frontBottom = optColor(obj, "frontBottom"),
        sheet = optColor(obj, "sheet"),
        paperAccent = optColor(obj, "paperAccent"),
    )

    private fun encodeFiles(f: FileColorOverrides): Map<String, Any?> = linkedMapOf<String, Any?>().apply {
        putColor("image", f.image)
        putColor("audio", f.audio)
        putColor("video", f.video)
        putColor("pdf", f.pdf)
        putColor("archive", f.archive)
        putColor("apk", f.apk)
        putColor("spreadsheet", f.spreadsheet)
        putColor("document", f.document)
        putColor("generic", f.generic)
        if (f.extensions.isNotEmpty()) {
            val extMap = linkedMapOf<String, Any?>()
            f.extensions.entries.sortedBy { it.key }.forEach { (ext, color) ->
                extMap[ext.lowercase(Locale.ROOT)] = formatArgbHex(color)
            }
            put("extensions", extMap)
        }
    }

    private fun decodeFiles(obj: Map<String, Any?>): FileColorOverrides {
        val extMap = linkedMapOf<String, Long>()
        optionalObject(obj, "extensions")?.forEach { (k, v) ->
            val key = k.trim().removePrefix(".").lowercase(Locale.ROOT)
            require(key.isNotEmpty()) { "Extension key must not be blank" }
            val hex = v as? String ?: throw IllegalArgumentException("Extension color must be a hex string: $k")
            extMap[key] = parseArgbHex(hex)
        }
        return FileColorOverrides(
            image = optColor(obj, "image"),
            audio = optColor(obj, "audio"),
            video = optColor(obj, "video"),
            pdf = optColor(obj, "pdf"),
            archive = optColor(obj, "archive"),
            apk = optColor(obj, "apk"),
            spreadsheet = optColor(obj, "spreadsheet"),
            document = optColor(obj, "document"),
            generic = optColor(obj, "generic"),
            extensions = extMap,
        )
    }

    private fun encodeChrome(c: ChromeColorOverrides): Map<String, Any?> = linkedMapOf<String, Any?>().apply {
        putColor("activePaneContainer", c.activePaneContainer)
        putColor("onActivePaneContainer", c.onActivePaneContainer)
        putColor("inactivePaneContainer", c.inactivePaneContainer)
        putColor("onInactivePaneContainer", c.onInactivePaneContainer)
        putColor("selectedItemContainer", c.selectedItemContainer)
        putColor("selectedBadgeContainer", c.selectedBadgeContainer)
        putColor("onSelectedBadge", c.onSelectedBadge)
        putColor("topBarContainer", c.topBarContainer)
        putColor("onTopBar", c.onTopBar)
        putColor("bottomBarContainer", c.bottomBarContainer)
        putColor("onBottomBar", c.onBottomBar)
    }

    private fun decodeChrome(obj: Map<String, Any?>) = ChromeColorOverrides(
        activePaneContainer = optColor(obj, "activePaneContainer"),
        onActivePaneContainer = optColor(obj, "onActivePaneContainer"),
        inactivePaneContainer = optColor(obj, "inactivePaneContainer"),
        onInactivePaneContainer = optColor(obj, "onInactivePaneContainer"),
        selectedItemContainer = optColor(obj, "selectedItemContainer"),
        selectedBadgeContainer = optColor(obj, "selectedBadgeContainer"),
        onSelectedBadge = optColor(obj, "onSelectedBadge"),
        topBarContainer = optColor(obj, "topBarContainer"),
        onTopBar = optColor(obj, "onTopBar"),
        bottomBarContainer = optColor(obj, "bottomBarContainer"),
        onBottomBar = optColor(obj, "onBottomBar"),
    )

    private fun MutableMap<String, Any?>.putColor(key: String, color: Long?) {
        if (color != null) put(key, formatArgbHex(color))
    }

    private fun optColor(obj: Map<String, Any?>, key: String): Long? {
        val raw = obj[key] ?: return null
        val text = raw as? String ?: throw IllegalArgumentException("Expected hex color string for $key")
        return parseArgbHex(text)
    }

    @Suppress("UNCHECKED_CAST")
    private fun optionalObject(obj: Map<String, Any?>, key: String): Map<String, Any?>? {
        val raw = obj[key] ?: return null
        return raw as? Map<String, Any?> ?: throw IllegalArgumentException("Expected JSON object for $key")
    }

    private fun writeJson(out: StringBuilder, value: Any?, indent: Int) {
        when (value) {
            null -> out.append("null")
            is Boolean, is Number -> out.append(value.toString())
            is String -> writeEscaped(out, value)
            is Map<*, *> -> {
                if (value.isEmpty()) {
                    out.append("{}")
                    return
                }
                out.append("{\n")
                val entries = value.entries.toList()
                entries.forEachIndexed { idx, (k, v) ->
                    repeat(indent + 2) { out.append(' ') }
                    writeEscaped(out, k.toString())
                    out.append(": ")
                    writeJson(out, v, indent + 2)
                    if (idx < entries.lastIndex) out.append(',')
                    out.append('\n')
                }
                repeat(indent) { out.append(' ') }
                out.append('}')
            }
            is List<*> -> {
                if (value.isEmpty()) {
                    out.append("[]")
                    return
                }
                out.append("[\n")
                value.forEachIndexed { idx, item ->
                    repeat(indent + 2) { out.append(' ') }
                    writeJson(out, item, indent + 2)
                    if (idx < value.lastIndex) out.append(',')
                    out.append('\n')
                }
                repeat(indent) { out.append(' ') }
                out.append(']')
            }
            else -> throw IllegalArgumentException("Unsupported JSON value: $value")
        }
    }

    private fun writeEscaped(out: StringBuilder, text: String) {
        out.append('"')
        for (c in text) {
            when (c) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (c.code < 0x20) out.append(String.format(Locale.ROOT, "\\u%04x", c.code)) else out.append(c)
            }
        }
        out.append('"')
    }

    private class Parser(private val src: String) {
        private var pos = 0
        private var depth = 0

        fun parseObject(): Map<String, Any?> {
            skipWhitespace()
            val result = readObject()
            skipWhitespace()
            require(pos == src.length) { "Unexpected trailing characters at position $pos" }
            return result
        }

        private fun readValue(): Any? {
            skipWhitespace()
            require(pos < src.length) { "Unexpected end of JSON" }
            return when (src[pos]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't' -> readLiteral("true", true)
                'f' -> readLiteral("false", false)
                'n' -> readLiteral("null", null)
                '-', in '0'..'9' -> readNumber()
                else -> throw IllegalArgumentException("Unexpected character '${src[pos]}' at position $pos")
            }
        }

        private fun readObject(): Map<String, Any?> {
            require(++depth <= 16) { "JSON nesting too deep" }
            expect('{')
            val map = linkedMapOf<String, Any?>()
            skipWhitespace()
            if (peek('}')) {
                pos++
                depth--
                return map
            }
            while (true) {
                skipWhitespace()
                val key = readString()
                skipWhitespace()
                expect(':')
                map[key] = readValue()
                skipWhitespace()
                when {
                    peek(',') -> pos++
                    peek('}') -> {
                        pos++
                        depth--
                        return map
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at position $pos")
                }
            }
        }

        private fun readArray(): List<Any?> {
            require(++depth <= 16) { "JSON nesting too deep" }
            expect('[')
            val list = mutableListOf<Any?>()
            skipWhitespace()
            if (peek(']')) {
                pos++
                depth--
                return list
            }
            while (true) {
                list += readValue()
                skipWhitespace()
                when {
                    peek(',') -> pos++
                    peek(']') -> {
                        pos++
                        depth--
                        return list
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at position $pos")
                }
            }
        }

        private fun readString(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < src.length) {
                val c = src[pos++]
                when {
                    c == '"' -> return sb.toString()
                    c == '\\' -> {
                        require(pos < src.length) { "Unterminated escape sequence" }
                        when (val esc = src[pos++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                require(pos + 4 <= src.length) { "Invalid unicode escape" }
                                val code = src.substring(pos, pos + 4).toInt(16)
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("Invalid escape \\$esc")
                        }
                    }
                    c.code < 0x20 -> throw IllegalArgumentException("Unescaped control character in string")
                    else -> sb.append(c)
                }
            }
            throw IllegalArgumentException("Unterminated JSON string")
        }

        private fun readLiteral(expected: String, value: Any?): Any? {
            require(src.regionMatches(pos, expected, 0, expected.length)) { "Invalid token at position $pos" }
            pos += expected.length
            return value
        }

        private fun readNumber(): Number {
            val start = pos
            if (peek('-')) pos++
            require(pos < src.length && src[pos].isDigit()) { "Invalid number at position $pos" }
            if (src[pos] == '0') pos++ else while (pos < src.length && src[pos].isDigit()) pos++
            var floating = false
            if (peek('.')) {
                floating = true
                pos++
                require(pos < src.length && src[pos].isDigit()) { "Invalid fraction at position $pos" }
                while (pos < src.length && src[pos].isDigit()) pos++
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                floating = true
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                require(pos < src.length && src[pos].isDigit()) { "Invalid exponent at position $pos" }
                while (pos < src.length && src[pos].isDigit()) pos++
            }
            val token = src.substring(start, pos)
            return if (floating) token.toDouble() else token.toLong()
        }

        private fun skipWhitespace() {
            while (pos < src.length && src[pos] in " \t\r\n") pos++
        }

        private fun peek(c: Char) = pos < src.length && src[pos] == c

        private fun expect(c: Char) {
            require(pos < src.length && src[pos] == c) { "Expected '$c' at position $pos" }
            pos++
        }
    }
}
