# v1.5.1 驗證紀錄

行為比較基準為 `d11037d`（v1.5.0）。伺服器都在本機的容器內，所以速度不代表真正的網路。

## 測試發現並修正的錯誤

| 問題 | 原因 | 修正後 |
|---|---|---|
| 要求加密的 Samba 共享回報「存取遭拒」，像是密碼錯誤（工單 02） | SMBJ 沒有表明可以加密 | 可以連線、讀取與寫入。不要求加密的共享維持原樣 |
| SFTP 傳送檔案每 32 KiB 停頓約 40 毫秒（工單 12） | 兩端互相等待對方的封包 | 傳送 8 MiB 從 7.7 秒降到 0.11 秒，驗證 512 MiB 從 20 秒降到 4 秒 |

## 自動測試

| 範圍 | 項目 |
|---|---:|
| 單元測試 | UNIT |
| 伺服器測試 | SERVER |
| 64 MiB 記憶體的大檔案測試 | 25 |
| Android 11 與 Android 16 裝置測試，各 | DEVICE |
| 縮減後的 App，Android 16 | 2 |

伺服器測試執行到的程式碼行數：SFTP 90%、NFS 96%、RPC 81%、SMB 79%、FTP 89%、串流 100%。v1.5.0 的單元測試為 0% 至 9%，當時沒有伺服器測試。

## 故意改壞

逐一改壞下列 38 處並執行測試，每一處都至少有一項測試失敗。v1.5.0 的單元測試只發現 19 處。

| 改壞的內容 | 發現的測試 |
|---|---|
| 所有位移、ZIP 內區段的位移截成 32 位元 | `LargeArchiveTest`、`FilePagesTest` |
| ZIP64 起點、長度截成 32 位元 | `LargeArchiveTest` |
| SMB、SFTP、FTP 的位移截成 32 位元 | `StreamingTest` |
| 對沒有 `REST` 的 FTP 伺服器提供串流 | `BasicFtpTest` |
| 不核對長度、不核對時間、提早結束卻不回報 | `ChangedFileTest` |
| 檢視器一次讀 64 MiB、搜尋使用 256 MiB 區塊 | `LargeFileTest`、`LargeServerFileTest` |
| ZIP 索引與宣告筆數沒有上限 | `LargeArchiveTest` |
| 清單筆數與字元數沒有上限 | `ListingBudgetTest` |
| 編輯器開啟任意大小的檔案 | `ArchiveAndTextTest` |
| 圖片記憶體、像素與中繼資料沒有上限 | `PictureLimitsTest` |
| 不保留 16 MiB、寫入中不檢查空間、出錯後留下暫存檔 | `WriteGuardTest` 等 |
| 分享快取的單次與合計上限、未完成與過期項目的清理 | `ExportCacheTest` |
| 下載前不檢查空間、不警告 | `DownloadTest` |
| 解壓總量、壓縮比、項目超出宣告長度、CRC、層數 | `ArchiveStorageTest`、`ArchiveAndTextTest`、`LargeArchiveTest` |
| 讀取器、區段沒有關閉 | `LargeArchiveTest` |
