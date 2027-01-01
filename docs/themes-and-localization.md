English | [繁體中文](zh-TW/themes-and-localization.md)

# Themes & Localization

Open **More options → Settings** from the top-right menu to manage appearance, color themes, language, browsing display options, download warning threshold, share cache, storage permissions, and license information in one place.

<p align="center">
  <img src="screenshots/settings-theme-light.png" alt="Settings with live theme preview in Light Ferro Green" width="270" />
  &nbsp;&nbsp;
  <img src="screenshots/settings-oled-zh-tw.png" alt="Settings with live theme preview in OLED Pure Black Violet (Traditional Chinese)" width="270" />
</p>

## Material 3 Theme System

Appearance mode and color theme are stored and configured **independently**, with an interactive live preview card at the top of Settings and immediate persistence:

- **Appearance modes:**
  - **Follow system** — tracks Android's system dark theme
  - **Light**
  - **Dark**
  - **OLED black** — overrides backgrounds and primary surfaces to pure `#000000` with low-luminance container tiers and crisp contrast, combinable with any color theme
- **Built-in color themes:**
  - **Ferro Green** (default)
  - **Ocean Blue**
  - **Graphite Gray**
  - **Violet**
  - **Amber Orange**
  - **Material You** — dynamic wallpaper colors on Android 12 (API 31) and newer (gracefully falls back to Ferro Green on Android 11)
- Edge-to-edge system status and navigation bar icon contrast updates dynamically with the resolved light/dark/OLED theme.

### Extensibility Architecture

To support future custom theming without breaking existing code, the theme engine defines:

- **Semantic UI tokens (`FerroColors` via `LocalFerroColors`):** Separate color groups alongside Material 3 `ColorScheme` for folder artwork (`FolderColors`), file categories with per-extension lookup overrides (`FileCategoryColors.extensionOverrides`), and dual-pane chrome (`CommanderChromeColors`: active/inactive pane tabs, selected row & badge, top/bottom toolbars).
- **Custom theme specification & JSON codec:** A versioned `CustomThemeSpec` (`schemaVersion = 1`) and dependency-free `ThemeJsonCodec` in `core/` supporting light/dark/OLED overrides, folder colors, extension colors, and chrome colors with forward-compatible unknown-field handling and validation.

See [ADR 0004](adr/0004-theme-system.md) for full technical details.

## Multi-Language Support (i18n)

- **Supported languages:** English (default fallback), Traditional Chinese (`zh-Hant`), and Simplified Chinese (`zh-Hans`).
- **System & per-app switching:** Choose **Follow system** or select any supported language inside **Settings → App language** without losing dual-pane paths, active pane focus, bookmarks, or active connections.
  - On **Android 13 (API 33)+**, the selection uses the native platform `LocaleManager` and stays synchronized with Android's system *App languages* setting.
  - On **Android 11–12 (API 30–32)**, the preference is persisted locally and applied through `attachBaseContext` and localized contexts.
- **Locale-aware formatting:** Dates, times (respecting the system 12/24-hour preference), file sizes, numeric counts, and batch-rename `[d]` / `[t]` tokens adapt automatically to the selected locale.
- **Structured core errors:** The Android-free `core/` storage layer reports structured `ErrorCode` values and parameters translated in the UI layer.

See [ADR 0003](adr/0003-i18n-and-errors.md) for architectural details.

---

Back to [README](../README.md) · Related: [ADR 0003](adr/0003-i18n-and-errors.md) · [ADR 0004](adr/0004-theme-system.md)
