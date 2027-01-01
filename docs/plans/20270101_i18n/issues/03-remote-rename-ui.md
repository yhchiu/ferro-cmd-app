# 03　連線、憑證與批次改名

`RemoteDialog`、`RemoteConnections`、`KeystoreCredentials`、`Credentials`、`RenameSettings`、`RenameSession`、`BatchRenameScreen` 共 147 處字串改用資源，包含生物辨識提示。改名代碼說明表只翻譯說明文字，代碼維持不變。

## 驗收

白名單移除上述檔案。en-XA 偽語系檢查各協定的連線表單、私鑰匯入、憑證選單和批次改名畫面。`NetworkBrowserTest`、`SavedLoginTest`、`SmbBrowserTest`、`SftpKeyTest`、`CredentialStoreTest` 在英文和繁中各通過一次。
