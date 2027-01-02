# 10　完整驗證與 v1.6.0

- 重新量測 v1.5.1 的項目，在 `verification.md` 並列兩版的速度、傳輸量、連線數與記憶體用量。
- 更新中英文 README、`large-files.md`、`network-storage.md`、`storage-and-permissions.md` 與 `TODO.md`。說明登入資料的保留方式、通知與記憶體快取上限。
- 整理一份實體裝置的試用清單：VLC 與一個其他播放器、Wi-Fi 與行動網路切換、關閉螢幕、播放兩小時、真正的 NAS、電量與發熱。最後由使用者一次試完。
- `versionName` 改為 `1.6.0`，`versionCode` 加一。

## 驗收

全部自動測試通過，含 Android 11、16 與縮減後的 APK。記憶體測試仍以 64 MiB 堆積通過。文件沒有宣稱未測試的項目。
