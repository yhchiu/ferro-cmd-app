# 0004　Material 3 主題系統與擴充契約

狀態為已採用。

## 背景

Ferro Commander 原先僅依系統深淺色切換固定配色，無法獨立選擇淺色、深色或 OLED 純黑，也缺乏多組配色與統一設定介面。同時需預留未來支援自訂顏色、資料夾與副檔名配色、介面元素配色與 JSON 匯入匯出的擴充彈性。

## 決策

- **外觀模式與配色分離**　將 `AppearanceMode`（跟隨系統、淺色、深色、OLED 純黑）與 `paletteId` 獨立儲存於 `settings` 偏好設定。OLED 純黑透過 `applyOledBlack()` 覆寫背景與表面為純黑（`#000000`）並提供低亮度階層容器與邊框，可與任何預設配色、Material You 動態配色或自訂主題組合使用。
- **預設配色與 Material You**　內建 Ferro 綠、海洋藍、石墨灰、紫羅蘭與琥珀橘五組 Material 3 淺／深色配色，並於 Android 12（API 31）以上提供 Material You 動態配色（Android 11 自動降級回 Ferro 綠並在設定頁明確標示）。狀態列與導覽列圖示對比隨解析後的深淺色動態調整。
- **語意化擴充 Token（`FerroColors`）**　透過 `LocalFerroColors` 提供三組與 Material 3 `ColorScheme` 並行的語意化顏色群組：
  - `FolderColors`：資料夾圖示的背板、漸層前板、內頁與空狀態強調色。
  - `FileCategoryColors`：各檔案分類配色與依副檔名覆寫的 `extensionOverrides` 查詢表。
  - `CommanderChromeColors`：作用中／非作用中窗格頁籤、選取項目背景與徽章、頂部與底部工具列配色。
- **自訂主題規格與 JSON 編解碼**　於核心層定義含版本號的 `CustomThemeSpec`（`schemaVersion = 1`）與不依賴外部套件的 `ThemeJsonCodec`。支援淺色／深色／OLED 純黑覆寫、資料夾配色、副檔名配色、介面區塊配色，對未知欄位採向前相容忽略策略，並驗證色碼格式與長度上限。

## 驗證

- `ThemeEngineTest` 驗證外觀模式與配色獨立運作、OLED 純黑表面為純黑、Material You 動態與降級回退，以及自訂主題對調色盤、資料夾、副檔名與窗格／選取／工具列的覆寫。
- `ThemeJsonCodecTest` 驗證完整規格往返序列化、未知欄位忽略、副檔名正規化與不合法輸入拒絕。
- 裝置測試 `SettingsAndThemeTest` 驗證即時預覽、切換持久化與重建保留，並透過實機截圖確認淺色、深色、OLED 純黑及多組配色的可讀性與對比度。
