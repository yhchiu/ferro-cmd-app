# v1.5.1 驗證紀錄

行為比較基準為 `d11037d`（v1.5.0）。伺服器都在本機的容器內，所以速度不代表真正的網路。

## 找到並修正的錯誤

| 問題 | 原因 | 修正後 |
|---|---|---|
| 要求加密的 Samba 共享回報「存取遭拒」，像是密碼錯誤（工單 02） | SMBJ 沒有表明可以加密 | 可以連線、讀取與寫入。不要求加密的共享維持原樣 |
| 訪客無法寫入只支援 SMB 2 的伺服器，複製在最後一步回報「存取遭拒」（工單 13） | 匿名登入不算檔案的擁有者 | 改用 Guest 登入，可以寫入、設定時間與移動 |
| SFTP 傳送檔案每 32 KiB 停頓約 40 毫秒（工單 12） | 兩端互相等待對方的封包 | 傳送 8 MiB 從 7.7 秒降到 0.11 秒，驗證 512 MiB 從 20 秒降到 4 秒 |

## 自動測試

| 範圍 | 項目 |
|---|---:|
| 單元測試 | 125 |
| 伺服器測試 | 84 |
| 64 MiB 記憶體的大檔案測試 | 25 |
| Android 11 與 Android 16 裝置測試，各 | 51 |
| 縮減後的 App，Android 16 | 3 |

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
| 串流讀取被替換的檔案、長度不同的檔案 | `ChangedFileTest` |
| NFS 的位移截成 32 位元 | `StreamingTest` |

另外改壞交給其他程式的部分 12 處，也都有測試失敗：

| 改壞的內容 | 發現的測試 |
|---|---|
| 中斷連線不撤銷、漏掉已開啟的檔案、漏掉 ZIP 內的檔案、撤銷到其他連線 | `StreamGrantsTest` |
| 授權與同時開啟的數量沒有上限、不會過期、名稱不符仍可開啟、關閉後仍佔名額 | `StreamGrantsTest` |
| 告訴播放器錯誤的長度、永遠讀到檔頭、關閉後留下執行緒 | `StreamFilesTest` |

`StreamFilesTest` 起初沒有發現「永遠讀到檔頭」，因為測試檔的每一頁內容都相同。改成每一頁都不同後才能發現。

縮減後的 App 分別拿掉 `proguard-rules.pro` 的規則：

| 拿掉的規則 | 結果 |
|---|---|
| SMBJ 事件處理的建構子 | 無法連線到 Samba，測試失敗 |
| Bouncy Castle | 無法連線到使用 Ed25519 主機金鑰的 SFTP 伺服器，以私鑰登入的測試失敗。以密碼登入的測試仍然通過，所以另外補上這一項 |
| SMBJ 的所有規則 | 測試仍然通過，沒有發現對這個 App 的影響。R8 把事件處理常式全部移除，SMBJ 不再於內部通知連線已關閉 |

## 傳輸量

播放 5 GiB、60 秒的影片：起播、跳到 45 秒、10 秒、30 秒，暫停後再播放。在 Android 11 與 16 的虛擬裝置上實際經過網路的數量：

| 來源 | 傳輸量 | 往返 | 重新連線 | App 快取 |
|---|---:|---:|---:|---:|
| SMB 3、SMB 2 | 1.7 至 1.8 MiB | 47 至 52 | 0 | 0 B |
| Samba 上 20 GiB ZIP 內的影片 | 1.7 MiB | 55 | 0 | 0 B |
| SFTP | 1.7 MiB | 76 至 79 | 0 | 0 B |
| NFS | 1.7 至 1.8 MiB | 66 至 71 | 0 | 0 B |
| FTP | 13.8 至 16.5 MiB | 38 至 39 | 14 至 15 | 0 B |

伺服器測試的基準，供 v1.6 比較：

| 伺服器 | 連續讀取 8.1 MiB，含跳轉：傳輸／往返／重新連線 | 輪流讀取兩處 2.5 MiB | 往返 50 ms 時讀取 4 MiB |
|---|---:|---:|---:|
| SMB 3、SMB 2、加密的 SMB | 8.1 MiB／134／0 | 2.5 MiB／45／0 | 3.3 秒（10 Mbit/s） |
| SFTP | 8.1 MiB／268／0 | 2.5 MiB／86／0 | 6.5 秒（5 Mbit/s） |
| NFS | 8.1 MiB／260／0 | 2.5 MiB／82／0 | 6.5 秒（5 Mbit/s） |
| FTP | 11.2 至 12.8 MiB／21／8 | 20.5 至 42.8 MiB／123／42 | 0.3 秒（約 110 Mbit/s） |

- SMB、SFTP 與 NFS 每次只等一個回應，所以速度由往返時間決定。往返 50 ms 時 SFTP 與 NFS 只有 5 Mbit/s，不足以播放一般的 1080p 影片。v1.6 的預先讀取處理這個問題。
- FTP 每次跳轉都要重新連線，並丟掉已經送出的資料。播放器輪流讀取影像與聲音時最明顯。
- 網路中斷時，SMB、SFTP 與 NFS 回報錯誤，SMB 大約 30 秒後才回報。FTP 會自行重新連線。自動重連在 v1.6 處理。

## 記憶體

以 64 MiB 的 Java 記憶體完成：

| 位置 | 操作 |
|---|---|
| 本機 | 檢視 20 GiB ZIP 內 5 GiB 的記錄檔、搜尋 2 GiB、複製 1 GiB、驗證並解壓 ZIP 內 1 GiB 的檔案、列出 200,000 個長檔名（依上限截斷並提示） |
| SMB、SFTP、FTP、NFS 各一次 | 檢視同樣的記錄檔、搜尋 128 MiB、驗證 512 MiB、往返複製 128 MiB |

## 裝置測試

- v1.5.1 規劃時，`BrowserTest#batchPreviewReordersCounterAndSupportsSearchReplace` 在沒有硬體加速的虛擬裝置失敗兩次。在 CI 的 Android 11 與 16 每次都通過，判斷是裝置太慢。
- 略過的測試只有 `CredentialStoreTest#cancelledUnlockPreservesStoredPolicyAndReleasesPendingKey`，它需要設定鎖屏。`SavedLoginTest` 的三段人工操作沒有在這一版重新執行。
- 整套檢查在 CI 連續三次全部通過。
- 測試不會悄悄略過：
  - 在 CI 沒有啟動伺服器時，伺服器測試失敗。在開發者的電腦則略過。
  - 裝置測試少了一個參數時，`device-tests.sh` 指出被略過的測試並回報失敗。
- 縮減後的 App 在 CI 只用 Android 16。三項測試在 Android 11 另外執行過一次，都通過。

## 沒有測試

- 實體手機、真正的 NAS、Wi-Fi 與行動網路。
- VLC、MX Player 等第三方播放器。
- 關閉螢幕或切換到其他 App 時繼續播放，屬於 v1.6。
- 中斷連線後播放器的畫面。播放器收到錯誤，但如何顯示由播放器決定。
