# 07　在 CI 執行裝置測試

在 06 的流程增加 `device` 工作，以 KVM 加速的虛擬裝置執行全部裝置測試，並用 `adb reverse` 接上 01 的伺服器。

- Android 11（API 30）與 Android 16（API 36）各一組，兩者都有供自動測試使用的 `aosp_atd` 映像。
- 現有需要參數的 SMB、FTP、SFTP、金鑰登入、NFS、ZIP 與大型 ZIP 測試一併執行。需要鎖屏設定的 `SavedLoginTest` 維持手動。
- `adb reverse` 佔用裝置上所有位址的埠，計算傳輸量的中繼站無法使用相同的埠。這些測試改用另外的埠，FTP 另有一個被動埠範圍不同的伺服器。
- 檢查略過的測試清單，出現不在允許清單的略過即失敗。
- 釐清 `BrowserTest#batchPreviewReordersCounterAndSupportsSearchReplace` 的失敗。能在 CI 重現就修正，無法重現則記錄在 `verification.md`。

## 驗收

兩個版本的裝置測試都通過。停用伺服器或拿掉參數時工作失敗。連續執行三次沒有時好時壞的測試。
