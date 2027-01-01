# 05　核心錯誤代碼

`StorageError` 改為攜帶列舉代碼和參數，英文說明保留給紀錄與除錯使用。`core/` 的 181 處錯誤，以及 Samba、FTP、NFS 錯誤對照表和批次改名的列狀態都改用代碼。`Order`、`ListFormat`、`SelectionScope` 的 `label` 移到 App 層。App 層的 17 處 `StorageError` 一併改寫。

在 `docs/adr/0003` 記錄錯誤代碼、`UiText` 及語言資源的決策。README 說明支援的語言，以及改名代碼 `[d]`、`[t]` 依語言格式化。

## 驗收

白名單清空。`core/` 仍沒有 `android.*` 匯入。單元測試改為比對錯誤代碼及參數，並確認每個代碼在英文和繁中都有對應字串。以回環測試服務觸發各協定的登入失敗、拒絕存取和空間不足，顯示對應語言的訊息。
