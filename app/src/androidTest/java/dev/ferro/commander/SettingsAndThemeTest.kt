package dev.ferro.commander

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import dev.ferro.commander.core.AppearanceMode
import dev.ferro.commander.core.Location
import dev.ferro.commander.core.ThemePreset
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SettingsAndThemeTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val vm get() = ViewModelProvider(ui.activity)[CommanderModel::class.java]

    private fun openSettings() {
        ui.onNodeWithContentDescription(ui.str(R.string.cd_more_options)).performClick()
        ui.onNodeWithText(ui.str(R.string.menu_settings)).performClick()
        ui.onNodeWithTag("settingsScreen").assertExists()
    }

    private fun resetDefaults(restoreLanguage: AppLanguage? = null) {
        ui.runOnIdle {
            val model = vm
            model.setAppearanceMode(AppearanceMode.System)
            model.setThemePalette(ThemePreset.FerroGreen)
            model.settingsOpen = false
            if (model.pane.options.hidden) model.update(model.pane.options.copy(hidden = false))
            model.activate(0)
            model.navigate(Location(PRIVATE), model.panes[0])
            model.navigate(Location(PRIVATE), model.panes[1])
            if (restoreLanguage != null) AppLocaleManager.apply(ui.activity, restoreLanguage)
        }
        ui.waitForIdle()
    }

    @Test fun appearanceModesAndColorPalettesPreviewAndPersistIndependently() {
        try {
            openSettings()
            ui.onNodeWithTag("themePreviewCard").assertExists()

            // Switch appearance mode independently to OLED black
            ui.onNodeWithTag("appearance_${AppearanceMode.OledBlack.id}").performScrollTo().performClick()
            ui.runOnIdle {
                assertEquals(AppearanceMode.OledBlack, vm.theme.appearance)
                val resolved = resolveFerroTheme(vm.theme, systemDark = false)
                assertTrue(resolved.ferroColors.isOledBlack)
                assertEquals(Color.Black, resolved.colorScheme.surface)
                assertEquals(Color.Black, resolved.colorScheme.background)
            }

            // Switch across all five built-in palettes and verify appearance stays OLED black
            for (preset in listOf(
                ThemePreset.OceanBlue,
                ThemePreset.GraphiteGray,
                ThemePreset.Violet,
                ThemePreset.AmberOrange,
                ThemePreset.FerroGreen,
            )) {
                ui.onNodeWithTag("palette_${preset.id}").performScrollTo().performClick()
                ui.runOnIdle {
                    assertEquals(AppearanceMode.OledBlack, vm.theme.appearance)
                    assertEquals(preset.id, vm.theme.paletteId)
                }
            }

            // Select Violet + Dark and verify persistence across Activity recreation
            ui.onNodeWithTag("appearance_${AppearanceMode.Dark.id}").performScrollTo().performClick()
            ui.onNodeWithTag("palette_${ThemePreset.Violet.id}").performScrollTo().performClick()
            ui.activityRule.scenario.recreate()
            ui.onNodeWithTag("settingsScreen").assertExists()
            ui.runOnIdle {
                assertEquals(AppearanceMode.Dark, vm.theme.appearance)
                assertEquals(ThemePreset.Violet.id, vm.theme.paletteId)
            }

            // Test Material You dynamic color when supported (API 31+)
            if (isDynamicColorSupported()) {
                ui.onNodeWithTag("palette_${ThemePreset.Dynamic.id}").performScrollTo().performClick()
                ui.runOnIdle { assertEquals(ThemePreset.Dynamic.id, vm.theme.paletteId) }
            }

            // Switch to Light mode while keeping palette independent
            ui.onNodeWithTag("appearance_${AppearanceMode.Light.id}").performScrollTo().performClick()
            ui.runOnIdle {
                assertEquals(AppearanceMode.Light, vm.theme.appearance)
                assertFalse(resolveFerroTheme(vm.theme, systemDark = true).ferroColors.isDark)
            }

            // Verify About section shows GPL v3 license & copyright notice
            ui.onNodeWithTag("settingsAboutLicense").performScrollTo().assertExists()
            ui.onNodeWithText("GNU GPL v3 · Copyright (C) Yu-Hsiung Chiu").assertExists()
            ui.onNodeWithTag("settingsAboutSource").performScrollTo().assertExists()
        } finally {
            resetDefaults()
        }
    }

    @Test fun languageSwitchUpdatesUiImmediatelyAndPreservesDualPaneState() {
        val initialLanguage = AppLocaleManager.current(ui.activity)
        val root = File(ui.activity.filesDir, PRIVATE)
        val folderA = File(root, "pane-a-dir")
        val folderB = File(root, "pane-b-dir")
        val created = File(folderB, "after-switch.txt")
        assertFalse(folderA.exists() || folderB.exists())
        try {
            assertTrue(folderA.mkdir())
            assertTrue(folderB.mkdir())
            ui.onNodeWithText(ui.str(R.string.nav_refresh)).performClick()
            ui.waitUntil(10_000) { ui.onAllNodesWithText(folderA.name).fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText(folderA.name).performClick()
            ui.waitUntil(10_000) { ui.runOnIdle { vm.panes[0].folder.name == folderA.name } }

            // Switch to Pane B and enter folderB + bookmark it
            ui.onNodeWithText("B").performClick()
            ui.waitUntil(10_000) { ui.onAllNodesWithText(folderB.name).fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText(folderB.name).performClick()
            ui.waitUntil(10_000) { ui.runOnIdle { vm.panes[1].folder.name == folderB.name } }
            ui.onNodeWithContentDescription(ui.str(R.string.cd_add_bookmark)).performClick()

            openSettings()

            fun switchLanguage(language: AppLanguage, expectedTitle: String, expectedAppearanceSection: String) {
                // Scroll past the bottom so settingsLanguage is clear of any transient snackbar.
                ui.onNodeWithTag("settingsFileAccess").performScrollTo()
                ui.onNodeWithTag("settingsLanguage").performScrollTo().performClick()
                ui.waitUntil(5_000) {
                    ui.onAllNodesWithTag("lang_${language.id}").fetchSemanticsNodes().isNotEmpty()
                }
                ui.onNodeWithTag("lang_${language.id}").performClick()
                ui.waitUntil(15_000) {
                    ui.onAllNodesWithText(expectedTitle).fetchSemanticsNodes().isNotEmpty()
                }
                ui.onNodeWithTag("settingsScreen").assertExists()
                ui.onNodeWithText(expectedAppearanceSection).assertExists()
                ui.runOnIdle {
                    assertEquals(1, vm.active)
                    assertEquals(folderA.name, vm.panes[0].folder.name)
                    assertEquals(folderB.name, vm.panes[1].folder.name)
                    assertTrue(vm.bookmarks.any { it.name == folderB.name })
                }
            }

            switchLanguage(AppLanguage.TraditionalChinese, "設定", "外觀與主題")
            switchLanguage(AppLanguage.SimplifiedChinese, "设置", "外观与主题")
            switchLanguage(AppLanguage.English, "Settings", "Appearance & theme")

            // Close settings and verify file creation works in preserved Pane B folder
            ui.onNodeWithContentDescription(ui.str(R.string.cd_close_settings)).performClick()
            ui.onNodeWithContentDescription(ui.str(R.string.cd_add)).performClick()
            ui.onNodeWithText(ui.str(R.string.menu_new_file)).performClick()
            ui.onNode(hasSetTextAction()).performTextInput(created.name)
            ui.onNodeWithText(ui.str(R.string.action_ok)).performClick()
            ui.waitUntil(10_000) { created.isFile }

            // Return to parent folders cleanly
            ui.onNodeWithContentDescription(ui.str(R.string.cd_remove_bookmark)).performClick()
            ui.onNodeWithContentDescription(ui.str(R.string.cd_parent_folder)).performClick()
            ui.onNodeWithText("A").performClick()
            ui.onNodeWithContentDescription(ui.str(R.string.cd_parent_folder)).performClick()
        } finally {
            created.delete()
            folderA.delete()
            folderB.delete()
            resetDefaults(initialLanguage)
        }
    }

    @Test fun hiddenFilesToggleInSettingsUpdatesBrowserAndPersists() {
        val root = File(ui.activity.filesDir, PRIVATE)
        val hiddenFile = File(root, ".secret-note.txt")
        assertFalse(hiddenFile.exists())
        try {
            hiddenFile.writeText("hidden")
            ui.onNodeWithText(ui.str(R.string.nav_refresh)).performClick()
            ui.waitForIdle()
            ui.onNodeWithText(hiddenFile.name).assertDoesNotExist()

            openSettings()
            ui.onNodeWithTag("settingsHiddenFiles").performScrollTo().performClick()
            ui.onNodeWithContentDescription(ui.str(R.string.cd_close_settings)).performClick()
            ui.waitUntil(10_000) { ui.onAllNodesWithText(hiddenFile.name).fetchSemanticsNodes().isNotEmpty() }

            ui.activityRule.scenario.recreate()
            ui.waitUntil(10_000) { ui.onAllNodesWithText(hiddenFile.name).fetchSemanticsNodes().isNotEmpty() }

            openSettings()
            ui.onNodeWithTag("settingsHiddenFiles").performScrollTo().performClick()
            ui.onNodeWithContentDescription(ui.str(R.string.cd_close_settings)).performClick()
            ui.waitUntil(10_000) { ui.onAllNodesWithText(hiddenFile.name).fetchSemanticsNodes().isEmpty() }
        } finally {
            hiddenFile.delete()
            resetDefaults()
        }
    }
}
