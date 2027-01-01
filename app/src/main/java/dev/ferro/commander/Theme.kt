package dev.ferro.commander

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import dev.ferro.commander.core.*
import java.util.Locale

private const val THEME_PREFS_NAME = "settings"
private const val KEY_APPEARANCE = "appearance_mode"
private const val KEY_PALETTE = "theme_palette"
private const val KEY_CUSTOM_THEME = "custom_theme_json"

@Immutable
data class FolderColors(
    val back: Color = Color(0xFFE89525),
    val frontTop: Color = Color(0xFFFFD065),
    val frontBottom: Color = Color(0xFFFFB132),
    val sheet: Color = Color(0xFFFFE6AE),
    val paperAccent: Color = Color(0xFF239486),
)

@Immutable
data class FileCategoryColors(
    val image: Color = Color(0xFF249977),
    val audio: Color = Color(0xFFB45CBD),
    val video: Color = Color(0xFF8866DA),
    val pdf: Color = Color(0xFFE06153),
    val archive: Color = Color(0xFFD78B20),
    val apk: Color = Color(0xFF4B9D42),
    val spreadsheet: Color = Color(0xFF298C72),
    val document: Color = Color(0xFF4088DE),
    val generic: Color = Color(0xFF768698),
    val extensionOverrides: Map<String, Color> = emptyMap(),
) {
    fun colorFor(extension: String): Color {
        val ext = extension.lowercase(Locale.ROOT)
        extensionOverrides[ext]?.let { return it }
        return when (ext) {
            "png", "jpg", "jpeg", "gif", "webp", "heic", "heif", "avif", "bmp" -> image
            "mp3", "wav", "aac", "flac", "ogg", "m4a" -> audio
            "mp4", "mkv", "mov", "webm", "avi" -> video
            "pdf" -> pdf
            "zip", "7z", "tar", "rar", "gz" -> archive
            "apk" -> apk
            "csv", "xls", "xlsx" -> spreadsheet
            "txt", "md", "doc", "docx", "json", "log" -> document
            else -> generic
        }
    }
}

@Immutable
data class CommanderChromeColors(
    val activePaneContainer: Color,
    val onActivePaneContainer: Color,
    val inactivePaneContainer: Color,
    val onInactivePaneContainer: Color,
    val selectedItemContainer: Color,
    val selectedBadgeContainer: Color,
    val onSelectedBadge: Color,
    val topBarContainer: Color,
    val onTopBar: Color,
    val bottomBarContainer: Color,
    val onBottomBar: Color,
)

@Immutable
data class FerroColors(
    val folder: FolderColors,
    val files: FileCategoryColors,
    val chrome: CommanderChromeColors,
    val isDark: Boolean,
    val isOledBlack: Boolean,
)

@Immutable
data class ResolvedTheme(
    val colorScheme: ColorScheme,
    val ferroColors: FerroColors,
)

object BuiltinPalettes {
    val ferroGreenLight = lightColorScheme(
        primary = Color(0xFF006E60),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFD3F3EA),
        onPrimaryContainer = Color(0xFF005347),
        secondary = Color(0xFF526371),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFD5E5F3),
        onSecondaryContainer = Color(0xFF243440),
        background = Color(0xFFF7F9FB),
        surface = Color.White,
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFF7F9FB),
        surfaceContainer = Color(0xFFF0F4F6),
        surfaceContainerHigh = Color(0xFFEAF0F3),
        surfaceContainerHighest = Color(0xFFE3EAEF),
        onSurface = Color(0xFF172736),
        onBackground = Color(0xFF172736),
        onSurfaceVariant = Color(0xFF596978),
        outlineVariant = Color(0xFFE1E7EC),
    )

    val ferroGreenDark = darkColorScheme(
        primary = Color(0xFF78DEC7),
        onPrimary = Color(0xFF00372E),
        primaryContainer = Color(0xFF124B44),
        onPrimaryContainer = Color(0xFFA5EFDF),
        secondary = Color(0xFFB6C6D5),
        onSecondary = Color(0xFF21323F),
        secondaryContainer = Color(0xFF384957),
        onSecondaryContainer = Color(0xFFD2E3F1),
        background = Color(0xFF11191F),
        surface = Color(0xFF141F26),
        surfaceContainerLowest = Color(0xFF0F171D),
        surfaceContainerLow = Color(0xFF1D2931),
        surfaceContainer = Color(0xFF233038),
        surfaceContainerHigh = Color(0xFF25353D),
        surfaceContainerHighest = Color(0xFF2C3D47),
        onSurface = Color(0xFFF0F5F7),
        onBackground = Color(0xFFF0F5F7),
        onSurfaceVariant = Color(0xFFAFBDC8),
        outlineVariant = Color(0xFF2E3B44),
    )

    val oceanBlueLight = lightColorScheme(
        primary = Color(0xFF0B5E9E),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFD4E8FF),
        onPrimaryContainer = Color(0xFF00335A),
        secondary = Color(0xFF4F6173),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFD4E4F5),
        onSecondaryContainer = Color(0xFF223344),
        background = Color(0xFFF6F9FC),
        surface = Color.White,
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFF6F9FC),
        surfaceContainer = Color(0xFFEDF3F8),
        surfaceContainerHigh = Color(0xFFE6EEF5),
        surfaceContainerHighest = Color(0xFFDEE8F1),
        onSurface = Color(0xFF162230),
        onBackground = Color(0xFF162230),
        onSurfaceVariant = Color(0xFF536475),
        outlineVariant = Color(0xFFDCE4EC),
    )

    val oceanBlueDark = darkColorScheme(
        primary = Color(0xFF8CCBFF),
        onPrimary = Color(0xFF003258),
        primaryContainer = Color(0xFF00497D),
        onPrimaryContainer = Color(0xFFCFE5FF),
        secondary = Color(0xFFB5C8DC),
        onSecondary = Color(0xFF1F3244),
        secondaryContainer = Color(0xFF36495C),
        onSecondaryContainer = Color(0xFFD1E4F8),
        background = Color(0xFF0F161E),
        surface = Color(0xFF131C26),
        surfaceContainerLowest = Color(0xFF0D131B),
        surfaceContainerLow = Color(0xFF1A2532),
        surfaceContainer = Color(0xFF202D3C),
        surfaceContainerHigh = Color(0xFF273647),
        surfaceContainerHighest = Color(0xFF2F4053),
        onSurface = Color(0xFFEEF4FA),
        onBackground = Color(0xFFEEF4FA),
        onSurfaceVariant = Color(0xFFA9B9C9),
        outlineVariant = Color(0xFF2B3948),
    )

    val graphiteGrayLight = lightColorScheme(
        primary = Color(0xFF434E59),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFDCE3EA),
        onPrimaryContainer = Color(0xFF222B34),
        secondary = Color(0xFF5D6670),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFE3E7EC),
        onSecondaryContainer = Color(0xFF2B323A),
        background = Color(0xFFF7F8FA),
        surface = Color.White,
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFF7F8FA),
        surfaceContainer = Color(0xFFEFF1F4),
        surfaceContainerHigh = Color(0xFFE8EBEE),
        surfaceContainerHighest = Color(0xFFE0E4E8),
        onSurface = Color(0xFF1B2026),
        onBackground = Color(0xFF1B2026),
        onSurfaceVariant = Color(0xFF5B636C),
        outlineVariant = Color(0xFFDFE3E8),
    )

    val graphiteGrayDark = darkColorScheme(
        primary = Color(0xFFC3CED9),
        onPrimary = Color(0xFF1F2730),
        primaryContainer = Color(0xFF394450),
        onPrimaryContainer = Color(0xFFDFE8F2),
        secondary = Color(0xFFB8C0C9),
        onSecondary = Color(0xFF252C34),
        secondaryContainer = Color(0xFF3C434B),
        onSecondaryContainer = Color(0xFFD4DCE4),
        background = Color(0xFF121417),
        surface = Color(0xFF171A1E),
        surfaceContainerLowest = Color(0xFF0E1013),
        surfaceContainerLow = Color(0xFF1E2227),
        surfaceContainer = Color(0xFF252A30),
        surfaceContainerHigh = Color(0xFF2D333A),
        surfaceContainerHighest = Color(0xFF353C44),
        onSurface = Color(0xFFF1F3F6),
        onBackground = Color(0xFFF1F3F6),
        onSurfaceVariant = Color(0xFFAEB6BF),
        outlineVariant = Color(0xFF333940),
    )

    val violetLight = lightColorScheme(
        primary = Color(0xFF644BA0),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFEAE0FF),
        onPrimaryContainer = Color(0xFF39226F),
        secondary = Color(0xFF615A72),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFE8DFF8),
        onSecondaryContainer = Color(0xFF2E283D),
        background = Color(0xFFF9F7FC),
        surface = Color.White,
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFF9F7FC),
        surfaceContainer = Color(0xFFF2EEF8),
        surfaceContainerHigh = Color(0xFFEBE5F4),
        surfaceContainerHighest = Color(0xFFE4DCEE),
        onSurface = Color(0xFF1D1A26),
        onBackground = Color(0xFF1D1A26),
        onSurfaceVariant = Color(0xFF615B70),
        outlineVariant = Color(0xFFE5DFEE),
    )

    val violetDark = darkColorScheme(
        primary = Color(0xFFD2BCFF),
        onPrimary = Color(0xFF371F6D),
        primaryContainer = Color(0xFF4D3686),
        onPrimaryContainer = Color(0xFFEBDEFF),
        secondary = Color(0xFFCBC1DC),
        onSecondary = Color(0xFF322B42),
        secondaryContainer = Color(0xFF494259),
        onSecondaryContainer = Color(0xFFE7DDF8),
        background = Color(0xFF15121B),
        surface = Color(0xFF1A1622),
        surfaceContainerLowest = Color(0xFF110E16),
        surfaceContainerLow = Color(0xFF221E2C),
        surfaceContainer = Color(0xFF2A2535),
        surfaceContainerHigh = Color(0xFF332D40),
        surfaceContainerHighest = Color(0xFF3C354A),
        onSurface = Color(0xFFF4F0FA),
        onBackground = Color(0xFFF4F0FA),
        onSurfaceVariant = Color(0xFFB8B0C8),
        outlineVariant = Color(0xFF383246),
    )

    val amberOrangeLight = lightColorScheme(
        primary = Color(0xFFA85100),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFFE2C7),
        onPrimaryContainer = Color(0xFF5B2800),
        secondary = Color(0xFF735A46),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFF7DFCC),
        onSecondaryContainer = Color(0xFF3A2718),
        background = Color(0xFFFCF8F5),
        surface = Color.White,
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFFCF8F5),
        surfaceContainer = Color(0xFFF6EFEA),
        surfaceContainerHigh = Color(0xFFEFE6DF),
        surfaceContainerHighest = Color(0xFFE8DDD4),
        onSurface = Color(0xFF241C16),
        onBackground = Color(0xFF241C16),
        onSurfaceVariant = Color(0xFF6E5D50),
        outlineVariant = Color(0xFFEAE0D8),
    )

    val amberOrangeDark = darkColorScheme(
        primary = Color(0xFFFFB77A),
        onPrimary = Color(0xFF542500),
        primaryContainer = Color(0xFF793800),
        onPrimaryContainer = Color(0xFFFFDCBE),
        secondary = Color(0xFFDEC1AB),
        onSecondary = Color(0xFF3E2B1C),
        secondaryContainer = Color(0xFF564131),
        onSecondaryContainer = Color(0xFFF8DDC8),
        background = Color(0xFF19130E),
        surface = Color(0xFF201812),
        surfaceContainerLowest = Color(0xFF140F0B),
        surfaceContainerLow = Color(0xFF281F18),
        surfaceContainer = Color(0xFF31261E),
        surfaceContainerHigh = Color(0xFF3B2E24),
        surfaceContainerHighest = Color(0xFF45362A),
        onSurface = Color(0xFFF8F2EC),
        onBackground = Color(0xFFF8F2EC),
        onSurfaceVariant = Color(0xFFC6B5A7),
        outlineVariant = Color(0xFF44372D),
    )

    fun scheme(preset: ThemePreset, dark: Boolean): ColorScheme = when (preset) {
        ThemePreset.FerroGreen, ThemePreset.Dynamic -> if (dark) ferroGreenDark else ferroGreenLight
        ThemePreset.OceanBlue -> if (dark) oceanBlueDark else oceanBlueLight
        ThemePreset.GraphiteGray -> if (dark) graphiteGrayDark else graphiteGrayLight
        ThemePreset.Violet -> if (dark) violetDark else violetLight
        ThemePreset.AmberOrange -> if (dark) amberOrangeDark else amberOrangeLight
    }

    fun swatchColor(preset: ThemePreset): Color = when (preset) {
        ThemePreset.FerroGreen -> Color(0xFF006E60)
        ThemePreset.OceanBlue -> Color(0xFF0B5E9E)
        ThemePreset.GraphiteGray -> Color(0xFF434E59)
        ThemePreset.Violet -> Color(0xFF644BA0)
        ThemePreset.AmberOrange -> Color(0xFFA85100)
        ThemePreset.Dynamic -> Color(0xFF006E60)
    }
}

fun applyOledBlack(base: ColorScheme): ColorScheme = base.copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0A0A0A),
    surfaceContainer = Color(0xFF121212),
    surfaceContainerHigh = Color(0xFF1B1B1B),
    surfaceContainerHighest = Color(0xFF242424),
    onBackground = Color(0xFFF5F7F8),
    onSurface = Color(0xFFF5F7F8),
    onSurfaceVariant = Color(0xFFB4BCC4),
    outlineVariant = Color(0xFF262626),
)

private fun ColorScheme.applyOverrides(overrides: PaletteColorOverrides?): ColorScheme {
    if (overrides == null) return this
    return copy(
        primary = overrides.primary?.let(::Color) ?: primary,
        onPrimary = overrides.onPrimary?.let(::Color) ?: onPrimary,
        primaryContainer = overrides.primaryContainer?.let(::Color) ?: primaryContainer,
        onPrimaryContainer = overrides.onPrimaryContainer?.let(::Color) ?: onPrimaryContainer,
        secondary = overrides.secondary?.let(::Color) ?: secondary,
        background = overrides.background?.let(::Color) ?: background,
        surface = overrides.surface?.let(::Color) ?: surface,
        surfaceContainerLow = overrides.surfaceContainerLow?.let(::Color) ?: surfaceContainerLow,
        surfaceContainer = overrides.surfaceContainer?.let(::Color) ?: surfaceContainer,
        surfaceContainerHigh = overrides.surfaceContainerHigh?.let(::Color) ?: surfaceContainerHigh,
        onSurface = overrides.onSurface?.let(::Color) ?: onSurface,
        onBackground = overrides.onSurface?.let(::Color) ?: onBackground,
        onSurfaceVariant = overrides.onSurfaceVariant?.let(::Color) ?: onSurfaceVariant,
        outlineVariant = overrides.outlineVariant?.let(::Color) ?: outlineVariant,
        error = overrides.error?.let(::Color) ?: error,
    )
}

private fun FolderColors.applyOverrides(overrides: FolderColorOverrides?): FolderColors {
    if (overrides == null) return this
    return copy(
        back = overrides.back?.let(::Color) ?: back,
        frontTop = overrides.frontTop?.let(::Color) ?: frontTop,
        frontBottom = overrides.frontBottom?.let(::Color) ?: frontBottom,
        sheet = overrides.sheet?.let(::Color) ?: sheet,
        paperAccent = overrides.paperAccent?.let(::Color) ?: paperAccent,
    )
}

private fun FileCategoryColors.applyOverrides(overrides: FileColorOverrides?): FileCategoryColors {
    if (overrides == null) return this
    return copy(
        image = overrides.image?.let(::Color) ?: image,
        audio = overrides.audio?.let(::Color) ?: audio,
        video = overrides.video?.let(::Color) ?: video,
        pdf = overrides.pdf?.let(::Color) ?: pdf,
        archive = overrides.archive?.let(::Color) ?: archive,
        apk = overrides.apk?.let(::Color) ?: apk,
        spreadsheet = overrides.spreadsheet?.let(::Color) ?: spreadsheet,
        document = overrides.document?.let(::Color) ?: document,
        generic = overrides.generic?.let(::Color) ?: generic,
        extensionOverrides = overrides.extensions.mapValues { Color(it.value) },
    )
}

private fun defaultChromeColors(scheme: ColorScheme) = CommanderChromeColors(
    activePaneContainer = scheme.primary,
    onActivePaneContainer = scheme.onPrimary,
    inactivePaneContainer = scheme.surfaceContainer,
    onInactivePaneContainer = scheme.onSurfaceVariant,
    selectedItemContainer = scheme.primaryContainer,
    selectedBadgeContainer = scheme.primary,
    onSelectedBadge = scheme.onPrimary,
    topBarContainer = scheme.surface,
    onTopBar = scheme.onSurface,
    bottomBarContainer = scheme.surfaceContainerLow,
    onBottomBar = scheme.onSurface,
)

private fun CommanderChromeColors.applyOverrides(overrides: ChromeColorOverrides?): CommanderChromeColors {
    if (overrides == null) return this
    return copy(
        activePaneContainer = overrides.activePaneContainer?.let(::Color) ?: activePaneContainer,
        onActivePaneContainer = overrides.onActivePaneContainer?.let(::Color) ?: onActivePaneContainer,
        inactivePaneContainer = overrides.inactivePaneContainer?.let(::Color) ?: inactivePaneContainer,
        onInactivePaneContainer = overrides.onInactivePaneContainer?.let(::Color) ?: onInactivePaneContainer,
        selectedItemContainer = overrides.selectedItemContainer?.let(::Color) ?: selectedItemContainer,
        selectedBadgeContainer = overrides.selectedBadgeContainer?.let(::Color) ?: selectedBadgeContainer,
        onSelectedBadge = overrides.onSelectedBadge?.let(::Color) ?: onSelectedBadge,
        topBarContainer = overrides.topBarContainer?.let(::Color) ?: topBarContainer,
        onTopBar = overrides.onTopBar?.let(::Color) ?: onTopBar,
        bottomBarContainer = overrides.bottomBarContainer?.let(::Color) ?: bottomBarContainer,
        onBottomBar = overrides.onBottomBar?.let(::Color) ?: onBottomBar,
    )
}

fun isDynamicColorSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

fun resolveFerroTheme(
    config: ThemeConfig,
    systemDark: Boolean,
    dynamicLight: ColorScheme? = null,
    dynamicDark: ColorScheme? = null,
): ResolvedTheme {
    val oled = config.appearance == AppearanceMode.OledBlack
    val dark = when (config.appearance) {
        AppearanceMode.System -> systemDark
        AppearanceMode.Light -> false
        AppearanceMode.Dark, AppearanceMode.OledBlack -> true
    }
    val custom = config.customTheme?.takeIf { config.isCustom }
    val basePreset = custom?.let { ThemePreset.fromId(it.basePreset) }
        ?: config.preset
        ?: ThemePreset.FerroGreen

    var scheme = when {
        custom == null && basePreset == ThemePreset.Dynamic -> {
            val dynamic = if (dark) dynamicDark else dynamicLight
            dynamic ?: BuiltinPalettes.scheme(ThemePreset.FerroGreen, dark)
        }
        else -> BuiltinPalettes.scheme(basePreset, dark)
    }

    if (oled) {
        scheme = applyOledBlack(scheme)
    }
    if (custom != null) {
        scheme = scheme.applyOverrides(if (dark) custom.dark else custom.light)
        if (oled) {
            scheme = scheme.applyOverrides(custom.oledBlack)
        }
    }

    val folder = FolderColors(paperAccent = scheme.primary).applyOverrides(custom?.folder)
    val files = FileCategoryColors().applyOverrides(custom?.files)
    val chrome = defaultChromeColors(scheme).applyOverrides(custom?.chrome)
    return ResolvedTheme(
        colorScheme = scheme,
        ferroColors = FerroColors(
            folder = folder,
            files = files,
            chrome = chrome,
            isDark = dark,
            isOledBlack = oled,
        ),
    )
}

val LocalFerroColors = staticCompositionLocalOf {
    resolveFerroTheme(ThemeConfig(), systemDark = false).ferroColors
}

val ferroColors @Composable get() = LocalFerroColors.current

@Composable
fun FerroTheme(
    config: ThemeConfig,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val context = LocalContext.current
    val useDynamic = !config.isCustom && config.preset == ThemePreset.Dynamic && isDynamicColorSupported()
    val dynamicLight = if (useDynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        dynamicLightColorScheme(context)
    } else null
    val dynamicDark = if (useDynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        dynamicDarkColorScheme(context)
    } else null
    val resolved = resolveFerroTheme(config, systemDark, dynamicLight, dynamicDark)
    CompositionLocalProvider(LocalFerroColors provides resolved.ferroColors) {
        MaterialTheme(colorScheme = resolved.colorScheme, content = content)
    }
}

class ThemePreferences(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences(THEME_PREFS_NAME, Context.MODE_PRIVATE))

    fun load(): ThemeConfig {
        val appearance = AppearanceMode.fromId(prefs.getString(KEY_APPEARANCE, null))
        val paletteId = prefs.getString(KEY_PALETTE, null) ?: ThemePreset.FerroGreen.id
        val custom = prefs.getString(KEY_CUSTOM_THEME, null)?.let { raw ->
            runCatching { ThemeJsonCodec.decode(raw) }.getOrNull()
        }
        val effectivePalette = when {
            paletteId.startsWith(CUSTOM_PALETTE_PREFIX) && custom != null -> paletteId
            ThemePreset.fromId(paletteId) != null -> paletteId
            else -> ThemePreset.FerroGreen.id
        }
        return ThemeConfig(appearance, effectivePalette, custom)
    }

    fun save(config: ThemeConfig) {
        prefs.edit {
            putString(KEY_APPEARANCE, config.appearance.id)
            putString(KEY_PALETTE, config.paletteId)
            val encoded = config.customTheme?.let { runCatching { ThemeJsonCodec.encode(it) }.getOrNull() }
            if (encoded != null) putString(KEY_CUSTOM_THEME, encoded) else remove(KEY_CUSTOM_THEME)
        }
    }
}
