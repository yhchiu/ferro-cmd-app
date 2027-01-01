package dev.ferro.commander

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import dev.ferro.commander.core.*
import org.junit.Assert.*
import org.junit.Test

class ThemeEngineTest {
    @Test fun appearanceModeAndPaletteAreIndependent() {
        val presets = listOf(
            ThemePreset.FerroGreen,
            ThemePreset.OceanBlue,
            ThemePreset.GraphiteGray,
            ThemePreset.Violet,
            ThemePreset.AmberOrange,
        )
        val primariesLight = presets.map {
            resolveFerroTheme(ThemeConfig(AppearanceMode.Light, it.id), systemDark = true).colorScheme.primary
        }
        assertEquals(presets.size, primariesLight.distinct().size)

        for (preset in presets) {
            val light = resolveFerroTheme(ThemeConfig(AppearanceMode.Light, preset.id), systemDark = true)
            assertFalse(light.ferroColors.isDark)
            assertFalse(light.ferroColors.isOledBlack)

            val dark = resolveFerroTheme(ThemeConfig(AppearanceMode.Dark, preset.id), systemDark = false)
            assertTrue(dark.ferroColors.isDark)
            assertFalse(dark.ferroColors.isOledBlack)
            assertNotEquals(Color.Black, dark.colorScheme.surface)

            val oled = resolveFerroTheme(ThemeConfig(AppearanceMode.OledBlack, preset.id), systemDark = false)
            assertTrue(oled.ferroColors.isDark)
            assertTrue(oled.ferroColors.isOledBlack)
            assertEquals(Color.Black, oled.colorScheme.background)
            assertEquals(Color.Black, oled.colorScheme.surface)
            assertEquals(dark.colorScheme.primary, oled.colorScheme.primary)
        }
    }

    @Test fun systemModeFollowsSystemDarkFlag() {
        val cfg = ThemeConfig(AppearanceMode.System, ThemePreset.OceanBlue.id)
        val day = resolveFerroTheme(cfg, systemDark = false)
        val night = resolveFerroTheme(cfg, systemDark = true)
        assertFalse(day.ferroColors.isDark)
        assertTrue(night.ferroColors.isDark)
        assertEquals(BuiltinPalettes.oceanBlueLight.primary, day.colorScheme.primary)
        assertEquals(BuiltinPalettes.oceanBlueDark.primary, night.colorScheme.primary)
    }

    @Test fun dynamicPaletteUsesProvidedSchemesAndSupportsOledBlack() {
        val dynLight = lightColorScheme(primary = Color(0xFF123456))
        val dynDark = darkColorScheme(primary = Color(0xFFABCDEF), surface = Color(0xFF1A1C1E))
        val cfgLight = ThemeConfig(AppearanceMode.Light, ThemePreset.Dynamic.id)
        val cfgOled = ThemeConfig(AppearanceMode.OledBlack, ThemePreset.Dynamic.id)

        assertEquals(Color(0xFF123456), resolveFerroTheme(cfgLight, false, dynLight, dynDark).colorScheme.primary)

        val oledDynamic = resolveFerroTheme(cfgOled, false, dynLight, dynDark)
        assertEquals(Color(0xFFABCDEF), oledDynamic.colorScheme.primary)
        assertEquals(Color.Black, oledDynamic.colorScheme.background)
        assertEquals(Color.Black, oledDynamic.colorScheme.surface)

        // Fallback when dynamic schemes are unavailable (e.g. Android 11)
        val fallback = resolveFerroTheme(cfgLight, false, null, null)
        assertEquals(BuiltinPalettes.ferroGreenLight.primary, fallback.colorScheme.primary)
    }

    @Test fun customThemeOverridesPaletteFolderExtensionsAndChrome() {
        val spec = CustomThemeSpec(
            id = "dev-theme",
            name = "Dev Theme",
            basePreset = ThemePreset.GraphiteGray.id,
            dark = PaletteColorOverrides(primary = 0xFF00E5FF),
            oledBlack = PaletteColorOverrides(outlineVariant = 0xFF112233),
            folder = FolderColorOverrides(back = 0xFF224466, frontTop = 0xFF336699),
            files = FileColorOverrides(
                pdf = 0xFFFF1744,
                extensions = mapOf("kt" to 0xFF7F52FF),
            ),
            chrome = ChromeColorOverrides(
                activePaneContainer = 0xFF004D40,
                selectedItemContainer = 0xFF1DE9B6,
                topBarContainer = 0xFF080808,
                bottomBarContainer = 0xFF0D0D0D,
            ),
        )
        val config = ThemeConfig(AppearanceMode.OledBlack, CUSTOM_PALETTE_PREFIX + spec.id, spec)
        val resolved = resolveFerroTheme(config, systemDark = false)

        assertEquals(Color(0xFF00E5FF), resolved.colorScheme.primary)
        assertEquals(Color.Black, resolved.colorScheme.surface)
        assertEquals(Color(0xFF112233), resolved.colorScheme.outlineVariant)
        assertEquals(Color(0xFF224466), resolved.ferroColors.folder.back)
        assertEquals(Color(0xFF336699), resolved.ferroColors.folder.frontTop)
        assertEquals(Color(0xFFFF1744), resolved.ferroColors.files.colorFor("pdf"))
        assertEquals(Color(0xFF7F52FF), resolved.ferroColors.files.colorFor("KT"))
        assertEquals(Color(0xFF004D40), resolved.ferroColors.chrome.activePaneContainer)
        assertEquals(Color(0xFF1DE9B6), resolved.ferroColors.chrome.selectedItemContainer)
        assertEquals(Color(0xFF080808), resolved.ferroColors.chrome.topBarContainer)
        assertEquals(Color(0xFF0D0D0D), resolved.ferroColors.chrome.bottomBarContainer)
    }
}
