package dev.ferro.commander.core

import java.util.Locale

const val CURRENT_THEME_SCHEMA_VERSION = 1
const val CUSTOM_PALETTE_PREFIX = "custom:"

enum class AppearanceMode(val id: String) {
    System("system"),
    Light("light"),
    Dark("dark"),
    OledBlack("oled_black");

    companion object {
        fun fromId(id: String?): AppearanceMode = entries.firstOrNull { it.id == id } ?: System
    }
}

enum class ThemePreset(val id: String) {
    FerroGreen("ferro_green"),
    OceanBlue("ocean_blue"),
    GraphiteGray("graphite_gray"),
    Violet("violet"),
    AmberOrange("amber_orange"),
    Dynamic("dynamic");

    companion object {
        fun fromId(id: String?): ThemePreset? = entries.firstOrNull { it.id == id }
    }
}

data class PaletteColorOverrides(
    val primary: Long? = null,
    val onPrimary: Long? = null,
    val primaryContainer: Long? = null,
    val onPrimaryContainer: Long? = null,
    val secondary: Long? = null,
    val background: Long? = null,
    val surface: Long? = null,
    val surfaceContainerLow: Long? = null,
    val surfaceContainer: Long? = null,
    val surfaceContainerHigh: Long? = null,
    val onSurface: Long? = null,
    val onSurfaceVariant: Long? = null,
    val outlineVariant: Long? = null,
    val error: Long? = null,
)

data class FolderColorOverrides(
    val back: Long? = null,
    val frontTop: Long? = null,
    val frontBottom: Long? = null,
    val sheet: Long? = null,
    val paperAccent: Long? = null,
)

data class FileColorOverrides(
    val image: Long? = null,
    val audio: Long? = null,
    val video: Long? = null,
    val pdf: Long? = null,
    val archive: Long? = null,
    val apk: Long? = null,
    val spreadsheet: Long? = null,
    val document: Long? = null,
    val generic: Long? = null,
    val extensions: Map<String, Long> = emptyMap(),
)

data class ChromeColorOverrides(
    val activePaneContainer: Long? = null,
    val onActivePaneContainer: Long? = null,
    val inactivePaneContainer: Long? = null,
    val onInactivePaneContainer: Long? = null,
    val selectedItemContainer: Long? = null,
    val selectedBadgeContainer: Long? = null,
    val onSelectedBadge: Long? = null,
    val topBarContainer: Long? = null,
    val onTopBar: Long? = null,
    val bottomBarContainer: Long? = null,
    val onBottomBar: Long? = null,
)

/**
 * Extensible custom theme definition designed for user-defined palettes,
 * folder and extension accent colors, active pane / selection / toolbar overrides,
 * and JSON theme import/export.
 */
data class CustomThemeSpec(
    val schemaVersion: Int = CURRENT_THEME_SCHEMA_VERSION,
    val id: String,
    val name: String,
    val basePreset: String = ThemePreset.FerroGreen.id,
    val light: PaletteColorOverrides? = null,
    val dark: PaletteColorOverrides? = null,
    val oledBlack: PaletteColorOverrides? = null,
    val folder: FolderColorOverrides? = null,
    val files: FileColorOverrides? = null,
    val chrome: ChromeColorOverrides? = null,
) {
    init {
        require(schemaVersion == CURRENT_THEME_SCHEMA_VERSION) { "Unsupported theme schema version: $schemaVersion" }
        require(id.isNotBlank()) { "Theme id must not be blank" }
        require(name.isNotBlank()) { "Theme name must not be blank" }
    }
}

data class ThemeConfig(
    val appearance: AppearanceMode = AppearanceMode.System,
    val paletteId: String = ThemePreset.FerroGreen.id,
    val customTheme: CustomThemeSpec? = null,
) {
    val preset: ThemePreset? get() = ThemePreset.fromId(paletteId)
    val isCustom: Boolean get() = paletteId.startsWith(CUSTOM_PALETTE_PREFIX) && customTheme != null
}

fun parseArgbHex(input: String): Long {
    val trimmed = input.trim()
    require(trimmed.startsWith("#")) { "Color must start with #: $input" }
    val hex = trimmed.substring(1)
    return when (hex.length) {
        6 -> 0xFF000000L or hex.toLong(16)
        8 -> hex.toLong(16) and 0xFFFFFFFFL
        else -> throw IllegalArgumentException("Color must be #RRGGBB or #AARRGGBB: $input")
    }
}

fun formatArgbHex(argb: Long): String {
    val value = argb and 0xFFFFFFFFL
    val alpha = (value ushr 24) and 0xFF
    return if (alpha == 0xFFL) {
        String.format(Locale.ROOT, "#%06X", value and 0xFFFFFFL)
    } else {
        String.format(Locale.ROOT, "#%08X", value)
    }
}
