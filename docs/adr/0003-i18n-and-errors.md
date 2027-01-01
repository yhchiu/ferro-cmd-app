# 0003　多國語系、錯誤代碼與文字解析架構

狀態為已採用。

## 背景

Ferro Commander 原先以繁體中文字串硬編碼於 UI 與 `core/` 核心層。為了支援英文、繁體中文與簡體中文，並保持核心儲存層不依賴 Android，需要將文字資源、錯誤回報與語言切換統一納入原生資源架構。

## 決策

- **原生字串資源**　使用 Android 原生 `strings.xml` 與 `plurals` 資源。`res/values/strings.xml` 為英文預設語系（搭配 `res/resources.properties` 設定 `unqualifiedResLocale=en`），`res/values-b+zh+Hant/` 支援繁體中文（涵蓋台灣、香港、澳門），`res/values-b+zh+Hans/` 支援簡體中文。開啟 `androidResources.generateLocaleConfig` 自動產生 `localeConfig`，並將 `MissingTranslation` 與 `MissingDefaultResource` 設為 Lint 錯誤。
- **跟隨系統與 App 獨立切換語言**　透過 `AppLocaleManager` 提供「跟隨系統」、英文、繁體中文與簡體中文選項，不引入 AppCompat 依賴。Android 13（API 33）以上直接讀寫系統 `LocaleManager.applicationLocales`，與系統「應用程式語言」同步；Android 11、12（API 30–32）則保存選擇並於 `MainActivity.attachBaseContext` 及 `Context.localizedContext()` 套用 `Configuration` 與 `Locale.setDefault()`。
- **核心層錯誤代碼**　`core/` 維持零 `android.*` 匯入。`StorageError` 改為攜帶 `ErrorDetail(code: ErrorCode, args: List<Any>)`，包含英文除錯說明以供紀錄與例外堆疊使用。`RenameRow.error` 與 `DownloadSpace.blocked` 同步改用 `ErrorDetail`，`Order`、`ListFormat`、`SelectionScope` 的顯示標籤移至 App 層。
- **`UiText` 與完整句型**　ViewModel 的提示、進度標題、窗格狀態、儲存空間標籤與登入錯誤皆以 `UiText` 表達，於畫面繪製時依目前 `Context` 解析，避免片段拼接。含數量的句子統一使用 `plurals`。
- **語系化格式**　日期、時間、精確秒數、容量與數字皆依目前設定的語系與系統 12/24 小時制格式化。批次改名的 `[d]` 與 `[t]` 代碼依預設語系（Android 13 以上跟隨 App 語言）格式化。
- **防漏與測試規範**　`LocalizationGuardTest` 掃描全部 `src/main/java` Kotlin 原始碼以杜絕硬編碼中日韓文字，並核對三語系字串鍵與佔位符完全一致。自動化測試皆改以錯誤代碼或資源 ID 解析文字，避免綁定特定語言。

## 驗證

- 單元測試涵蓋所有 `ErrorCode` 映射完整性、三語系鍵與格式符一致、零硬編碼掃描與跨語系數字／容量格式。
- Debug 版啟用 `en-XA` 與 `ar-XB` 偽語系以驗證截斷、漏抽與 RTL 鏡像。
- 完整裝置測試套件在英文、繁體中文、簡體中文三語系下各自執行通過，且 R8 縮減後的 `preview` APK 保留全部支援語系。
