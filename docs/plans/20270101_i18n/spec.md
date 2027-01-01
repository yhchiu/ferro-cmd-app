# 多國語言

比較基準為 `1cf0e05`。

## 現況

App 只提供繁體中文，`res/values/` 沒有字串資源。Kotlin 原始碼共有 703 處中文字串常值，去除重複後 579 句，50 處以字串樣板插入變數。檢查時未發現中文字串被當作比對鍵或寫入偏好設定，切換語言不影響已儲存的連線、書籤和改名預設。

| 範圍 | 字串常值 | 其中 `StorageError` | 工單 |
|---|---:|---:|---|
| 主畫面、檔案操作、檢視器 | 293 | 6 | 02 |
| 連線、憑證、批次改名 | 147 | 7 | 03 |
| `CommanderModel` | 49 | 4 | 04 |
| `core/` | 214 | 181 | 05 |

另有 `Design.kt` 和 `ConflictDialog.kt` 以 `Locale.TAIWAN` 固定日期格式。單元測試有 31 處、裝置測試有 259 處中文字串。

## 決策

標示「待確認」的項目需要先決定，其餘為建議做法。

1. **支援語言（待確認）**　第一階段提供英文和繁體中文。簡體中文、日文等之後各開一張工單，架構完成後只需新增翻譯檔及校對。
2. **預設語言（待確認）**　`values/` 放英文，繁中放 `values-b+zh+Hant/`，涵蓋台灣、香港和澳門。系統語言不在支援清單時顯示英文。若要保留繁中為預設，改成 `values/` 放繁中、`values-en/` 放英文，其餘工單不變。
3. **語言設定（待確認）**　Android 13 以上以 `generateLocaleConfig` 提供系統的「應用程式語言」設定。Android 11、12 跟隨系統語言，不加入 AppCompat，也不提供 App 內的語言選單。
4. App 名稱 Ferro Commander、協定名稱、容量單位及改名代碼（如 `[N]`、`[YMD]`）維持原樣。
5. `core/` 維持不依賴 Android。`StorageError` 改為攜帶錯誤代碼和參數，由 App 層轉成文字。在工單 05 寫成 ADR 0003。
6. 每個句子以完整句型翻譯，不以片段拼接。含數量的句子使用 plurals。
7. 改名代碼 `[d]`、`[t]` 依預設語言格式化，目前跟隨系統語言。Android 13 以上指定 App 語言後改為跟隨 App 語言，產生的檔名可能隨之改變，在 README 說明。

## 做法

- **`UiText`**　ViewModel 和錯誤只傳遞字串 ID、數量及參數，畫面顯示時才解析成文字。Activity 因切換語言重建後，訊息會以新語言顯示。
- **防止遺漏**　單元測試掃描 `src/main/java` 的 Kotlin 字串常值，出現中日韓字元即失敗。初期以檔案白名單排除未處理的檔案，每張工單移除對應項目，最後白名單為空。Lint 將 `MissingTranslation` 和 `MissingDefaultResource` 設為錯誤。
- **繁中原文**　抽出的繁中字串逐字沿用原文，只把樣板變數換成 `%1$s` 等佔位符。需要改寫的句子另外列出。
- **偽語系**　debug 版開啟 `isPseudoLocalesEnabled`。以 en-XA 找出截斷及漏抽的文字，以 ar-XB 檢查 RTL 鏡像。Manifest 已設定 `supportsRtl`。
- **測試**　每張工單一併修改受影響的測試。裝置測試改以 `targetContext.getString(R.string.…)` 取得文字，不綁定特定語言。
- **發佈**　各工單完成後可以提交，但完成 06 前不發佈。中途版本在英文環境可能混雜中英文。

## 用語

抽出字串時依下表翻譯，避免同一概念出現多種英文說法。06 再統一校對。

| 繁中 | 英文 |
|---|---|
| 窗格 | pane |
| 位置 | location |
| 儲存空間 | storage |
| 書籤 | bookmark |
| 進階選取 | advanced selection |
| 貼到這裡 | paste here |
| 略過／覆寫／覆寫較舊 | skip / overwrite / overwrite older |
| 分頁檢視 | paged viewer |
| 分享快取 | share cache |
| 串流開啟／下載後開啟 | stream / download and open |
| 檢查中斷作業 | check interrupted operations |
| 記住密碼 | remember password |
| 清除已儲存的憑證 | clear saved credentials |
| 中斷連線／移除連線 | disconnect / remove connection |
| 批次重新命名 | batch rename |

## 工作量

粗估 6 至 8 個人天，包含英文翻譯初稿及裝置測試，不含第三種語言。

| 工單 | 人天 |
|---|---:|
| 01 字串資源架構與檢查 | 0.5 |
| 02 主畫面與檔案操作 | 1.5 |
| 03 連線、憑證與批次改名 | 1 |
| 04 ViewModel 訊息 | 1 |
| 05 核心錯誤代碼 | 1.5 |
| 06 英文校對與全語系驗證 | 1–2 |

## 不做

- App 內語言選單。
- 翻譯 README 與 `docs/`，目前維持繁中。
