# 10　縮減後 APK 的串流測試

新增 `:e2e` 測試模組，以 UiAutomator 從外部操作 `preview` 版。這一版使用與正式版相同的 R8 與資源縮減規則，只有簽章不同。

操作真正的畫面：新增 Samba 與 SFTP 連線、瀏覽、用 08 的播放器串流開啟影片、跳到檔尾檢視 20 GiB ZIP 內的記錄檔、中斷連線。

在 07 的 Android 16 工作執行一次。發佈流程先跑這項測試，通過才發佈。

## 驗收

拿掉 `proguard-rules.pro` 中 SMBJ 或 Bouncy Castle 的規則時，測試失敗。
