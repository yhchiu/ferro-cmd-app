[English](../testing.md) | 繁體中文

# 測試與整合驗證指南

## 自動執行的項目

推送 `master`、建立 Pull Request 或推送名稱為 `check/…` 的分支時，[`check.yml`](../../.github/workflows/check.yml) 會執行以下全部項目，只修改文件時除外。同一分支有新的推送時會停止舊的執行。

| 工作 | 指令 |
| --- | --- |
| Unit tests and lint | `./gradlew testDebugUnitTest testPreviewUnitTest lintDebug` |
| Large files and servers | `tools/with-test-servers.sh ./gradlew serverTest largeFileTest` |
| Android 30 與 Android 36 | `tools/with-test-servers.sh tools/device-tests.sh` |
| Minified app | `tools/with-test-servers.sh tools/preview-tests.sh` |

[發布流程](releasing.md)也會先測試縮減後的 App，通過才發布。

## 單元測試與 Lint

```sh
./gradlew testDebugUnitTest lintDebug
```

- **單元測試**不需要網路或裝置，涵蓋跨來源傳輸、衝突決策、取消、搜尋、進階選取、清單匯出、ZIP 安全邊界、文字儲存、超過 4 GiB 的位移、記憶體與儲存空間上限、讀取期間變動的檔案、串流授權、預先讀取、自動重連，以及結構化錯誤代碼映射（`ErrorMappingTest`）、防漏翻譯與零硬編碼守衛（`LocalizationGuardTest`）、主題解析（`ThemeEngineTest`）與 JSON 主題編解碼（`ThemeJsonCodecTest`）。
- **Lint** 將 `MissingTranslation` 與 `MissingDefaultResource` 設為建置錯誤。

## 測試伺服器

`tools/with-test-servers.sh 指令` 需要 Docker。它會啟動[一個容器](../../tools/test-servers)提供下列伺服器，執行指令，結束後移除容器。伺服器只監聽 `127.0.0.1`。帳號 `tester` 與密碼是公開的測試值。

| 伺服器 | 連接埠 |
| --- | --- |
| Samba：SMB 3、最高 SMB 2.1、全部加密 | 1446、1447、1448 |
| OpenSSH：密碼登入、私鑰登入 | 2222、2622 至 2624 |
| FTP：支援與不支援 `REST`、`MLST`、`MLSD` | 2121 與 2122、2120。資料：23000 至 23029、23100 至 23129、24000 至 24029 |
| FTP：不支援 `MLST` 與 `MLSD`，每個用戶端只允許兩條連線 | 2123。資料：25000 至 25029 |
| FTP：一次只傳送一個檔案 | 2124。資料：26000 至 26029 |
| NFSv3：rpcbind、NFS、mountd | 1111、2049、20048 |
| 提供 `tester` 的密碼給裝置測試 | 2625 |

伺服器共用幾乎不佔空間的稀疏檔：後半段位於 4 GiB 之後的 5 GiB 影片、含 5 GiB 記錄檔的 20 GiB ZIP、在幾個位置標示自身位移的 6 GiB 檔案，以及含 20 萬個長檔名的資料夾。說明見 [fixtures.py](../../tools/test-servers/fixtures.py)。

## 大檔案與伺服器

```sh
tools/with-test-servers.sh ./gradlew serverTest largeFileTest
```

- **`serverTest`** 對真正的伺服器讀取與傳送：2、4、5 GiB 前後的位置、跳轉、多個讀取同時進行、連線中斷後自動恢復，以及期間變動的檔案，並統計串流的傳輸量、請求數與連線數。
- **`largeFileTest`** 以 64 MiB 堆積複製、搜尋、驗證、解壓與檢視數 GiB 的檔案。

沒有伺服器時，這些測試會略過，在 CI 則視為失敗。

## 裝置測試

```sh
tools/with-test-servers.sh tools/device-tests.sh
```

請在乾淨的手機尺寸模擬器執行，並保持預設**未授予所有檔案存取權**，以便驗證私人空間操作。測試會建立與刪除檔案。這個指令以 `adb reverse` 轉送連接埠並安裝 App，應執行的測試被略過時視為失敗。

- Compose 測試涵蓋雙窗格手勢、排序、選取歷程、清單匯出、跨窗格貼上、同名衝突、刪除確認、文字編輯、ZIP 往返、設定持久化、獨立主題／OLED 純黑切換、語言即時切換不影響雙窗格狀態，以及登入、書籤與移除連線。
- `PlaybackTest` 從檔案清單開啟各種伺服器上的影片與 ZIP 內的影片，以使用 Android `MediaPlayer` 的[小型播放器](../../player)播放。測試確認畫面出現、跳轉三處、暫停、統計傳輸量、中斷網路 5 秒，並在播放期間中斷連線。其中一部影片在關閉 App 的畫面後繼續播放。播放器無法使用的檔案必須詢問是否下載。播放器不包含在 App 內。
- `BackgroundTest` 檢查串流服務何時開始與結束，以及關閉畫面後重新開啟時能接回原本的連線。
- `TransferTest` 從 Samba 複製 5 GiB 的影片，期間旋轉、切到背景並關閉畫面，再核對校驗碼。另外從通知取消、在背景等待使用者決定，並讓 Android 15 以上允許的時間用完，確認沒有留下未完成的檔案。需要 5.5 GB 可用空間。
- `StreamFilesTest` 反覆開關串流，確認沒有留下執行緒或描述元。

`./gradlew :app:connectedDebugAndroidTest` 只執行不需要伺服器的項目。所有裝置測試皆透過 Android 字串資源與 `ErrorCode` 驗證，可在英文（`en`）、繁體中文（`zh-Hant`）與簡體中文（`zh-Hans`）下通過。

只執行一個類別時，加上名稱：

```sh
tools/with-test-servers.sh tools/device-tests.sh \
  -Pandroid.testInstrumentationRunnerArguments.class=dev.ferro.commander.PlaybackTest
```

`SavedLoginTest` 另有三段需要鎖屏與人工操作。依序以 `-e lockPhase create`、`cancel`、`restart`（每次間強制停止 App）驗證生物辨識／鎖屏驗證流程。

## 縮減後的 App

```sh
tools/with-test-servers.sh tools/preview-tests.sh
```

從外部操作 `preview` 版，它與正式版只有簽章不同。R8 會移除及重新命名程式碼，而 Samba 與 SSH 程式庫會以名稱尋找部分類別。測試會連線到 Samba 與 SFTP、檢視 20 GiB ZIP 內記錄檔的結尾、播放影片（包括在背景播放，超過 Android 凍結 App 的時間）、中斷連線，並以加密的 Ed25519 私鑰登入。裝置語言必須是英文，而且不能有系統的檔案選擇器，`aosp_atd` 系統映像符合這個條件。執行時會清除 App 儲存在裝置上的所有資料。

## 讀取伺服器上的 ZIP

`RemoteZipTest` 禁止整包循序讀取，統計在約 512 MiB 的 `Library.zip` 列目錄與開啟 `Samples/Tiny.txt` 時 SMB 實際回傳的位元組數（Android 11 實測 536,879,811 B 壓縮檔：索引 325 B、讀取文字檔 101 B，含 SMB 封裝合計 3,984 B）。

## 沒有測試的項目

實體手機、VLC 等第三方播放器、真正的 NAS、Wi-Fi 與行動網路，以及關閉螢幕後長時間播放。這些項目列在[手機試用清單](../plans/20270102_streaming-reliability/device-trial.md)。

## 實測驗證紀錄

- [網路連線與憑證驗證](../plans/20261231_connections/verification.md)
- [大檔與壓縮檔驗證](../plans/20261231_large-files/verification.md)
- [大檔案與串流測試](../plans/20270102_large-file-tests/verification.md)
- [串流播放與背景傳輸](../plans/20270102_streaming-reliability/verification.md)
- [多國語系、主題與設定頁驗證](../plans/20270101_i18n/verification.md)

---

返回 [README](../../README.zh-TW.md) · 延伸閱讀：[自行建置指南](building.md)
