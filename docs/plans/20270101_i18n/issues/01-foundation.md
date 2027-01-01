# 01　字串資源架構與檢查

建立 `values/strings.xml` 和 `values-b+zh+Hant/strings.xml`，新增 `res/resources.properties` 指定未限定資源的語言，開啟 `androidResources.generateLocaleConfig`。新增 `UiText`，支援字串 ID、plurals、參數及原始文字，提供 Compose 和 `Context` 的解析函式。

加入原始碼掃描測試和檔案白名單。Lint 將 `MissingTranslation`、`MissingDefaultResource` 設為錯誤，debug 版開啟偽語系。

## 驗收

從白名單移除任一未處理的檔案，掃描測試就失敗。合併後的 Manifest 含 `android:localeConfig`，Android 16 的系統設定可以選擇 App 語言。組建、單元測試及 Lint 通過。
