[English](../themes-and-localization.md) | 繁體中文

# 多國語系與主題系統

從右上角 **更多選項 → 設定** 可統一管理外觀模式、主題配色、應用程式語言、瀏覽顯示（隱藏檔案、檔名行數）、下載警告門檻、分享快取、檔案存取權限與授權資訊。

<p align="center">
  <img src="../screenshots/settings-theme-light.png" alt="設定頁面與淺色 Ferro 綠即時預覽" width="270" />
  &nbsp;&nbsp;
  <img src="../screenshots/settings-oled-zh-tw.png" alt="設定頁面與 OLED 純黑紫羅蘭即時預覽" width="270" />
</p>

## Material 3 主題系統

外觀模式與主題配色**彼此獨立設定**，設定頁頂部提供互動式即時預覽卡片，切換立即生效並持久化保存：

- **外觀模式：**
  - **跟隨系統** — 同步 Android 系統深淺色
  - **淺色**
  - **深色**
  - **OLED 純黑** — 將背景與主表面覆寫為純黑 `#000000` 並搭配低亮度階層容器，可自由組合任意主題配色
- **內建主題配色：**
  - **Ferro 綠**（預設）
  - **海洋藍**
  - **石墨灰**
  - **紫羅蘭**
  - **琥珀橘**
  - **Material You** — Android 12（API 31）以上依系統桌布動態取色（Android 11 自動降級回 Ferro 綠）
- 系統狀態列與導覽列圖示對比會隨解析後的淺色／深色／OLED 純黑模式動態調整。

### 架構擴充性

主題引擎預留了未來自訂配色與匯入匯出的完整契約：

- **語意化顏色 Token（`LocalFerroColors` / `FerroColors`）：** 與 Material 3 `ColorScheme` 並行提供資料夾配色（`FolderColors`）、檔案分類與副檔名覆寫查詢表（`FileCategoryColors.extensionOverrides`）及雙窗格介面元素配色（`CommanderChromeColors`：作用中／非作用中窗格、選取項目與徽章、頂部／底部工具列）。
- **自訂主題規格與 JSON 編解碼：** 核心層定義含版本號的 `CustomThemeSpec`（`schemaVersion = 1`）與無外部套件依賴的 `ThemeJsonCodec`，支援淺色／深色／OLED 覆寫、資料夾與副檔名配色、介面區塊配色及向前相容欄位驗證。

完整架構決策請見 [ADR 0004](../adr/0004-theme-system.md)。

## 多國語系（i18n）

- **支援語系：** 繁體中文（`zh-Hant`）、簡體中文（`zh-Hans`）與英文（`en`，預設回退語系）。
- **跟隨系統與獨立切換：** 在 **設定 → 應用程式語言** 切換語系時，介面文字即時更新，且不影響雙窗格目前目錄、作用中窗格、書籤與已連線的遠端工作階段。
  - **Android 13（API 33）以上：** 直接使用原生 `LocaleManager`，與系統「應用程式語言」設定雙向同步。
  - **Android 11–12（API 30–32）：** 持久化設定並透過 `attachBaseContext` 與語系化 `Context` 套用。
- **語系化格式：** 日期、時間（配合系統 12/24 小時制）、檔案容量、數字與批次重新命名的 `[d]`、`[t]` 代碼皆依語系格式化。
- **核心層錯誤代碼化：** `core/` 維持零 Android 依賴，錯誤以結構化 `ErrorCode` 與參數回報，由 UI 層統一翻譯。

完整架構決策請見 [ADR 0003](../adr/0003-i18n-and-errors.md)。

---

返回 [README](../../README.zh-TW.md) · 延伸閱讀：[ADR 0003](../adr/0003-i18n-and-errors.md) · [ADR 0004](../adr/0004-theme-system.md)
