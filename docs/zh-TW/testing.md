[English](../testing.md) | 繁體中文

# 測試與整合驗證指南

## 單元測試與 Lint

```sh
./gradlew testDebugUnitTest lintDebug
./gradlew testPreviewUnitTest lintPreview
```

- **單元測試**涵蓋跨來源傳輸、衝突決策、取消、搜尋、進階選取、清單匯出、ZIP 安全邊界與文字儲存，以及結構化錯誤代碼映射（`ErrorMappingTest`）、防漏翻譯與零硬編碼守衛（`LocalizationGuardTest`）、主題解析（`ThemeEngineTest`）與 JSON 主題編解碼（`ThemeJsonCodecTest`）。
- **Lint** 將 `MissingTranslation` 與 `MissingDefaultResource` 設為建置錯誤。

## Compose 裝置測試

```sh
./gradlew connectedDebugAndroidTest
```

請在乾淨的手機尺寸模擬器執行，並保持預設**未授予所有檔案存取權**，以便驗證私人空間操作。裝置測試涵蓋雙窗格手勢、排序、選取歷程、清單匯出、跨窗格貼上、同名衝突、刪除確認、文字編輯、ZIP 往返、設定持久化、獨立主題／OLED 純黑切換，以及語言即時切換不影響雙窗格狀態。

所有裝置測試皆透過 Android 字串資源與 `ErrorCode` 驗證，可在英文（`en`）、繁體中文（`zh-Hant`）與簡體中文（`zh-Hans`）三語系下直接通過。需要外部伺服器的整合測試在未傳入參數時會自動略過。

## 選用的 Samba 整合測試

請使用隔離的測試共享與乾淨模擬器（測試會建立與刪除檔案）：

1. 建立可寫的訪客共享 `Public` 與僅允許測試帳號 `tester` 存取的可寫共享 `Files`，每次產生新的一次性密碼。
2. 用 `adb reverse` 將模擬器本機埠轉送至測試伺服器。
3. 安裝 Debug APK 與 AndroidTest APK，並以 `adb reverse` 將裝置 TCP `2625` 轉送至隔離的記憶體密碼服務：每次請求先送出 1 位元組長度，再送出 1 至 128 位元組可列印非空白 ASCII 密碼（密碼僅留存記憶體，勿寫入檔案、命令列或日誌）。
4. 使用 `AndroidJUnitRunner` 傳入 `-e smbPort <port>` 執行 `SmbIntegrationTest` 與 `SmbBrowserTest`，涵蓋帳密與訪客登入、串流傳輸、取消、同名保護、唯讀共享、書籤重連與移除連線。
5. 另以啟用 R8 的 `preview` APK 搭配真實共享驗證登入、列目錄與讀檔，確認執行期反射載入的事件處理器可用。

## 選用的 NFSv3、FTP 與 SFTP 整合測試

於隔離環境將下節產生的 `Library.zip` 放入測試帳號可寫入的 `/srv/storage`。FTP 根目錄指向該目錄並開啟唯讀匿名登入；OpenSSH 啟用 SFTP 密碼登入；NFSv3 以 UID/GID `1000` 匯出該目錄。透過 `adb reverse` 將模擬器的 `2121`（FTP）、`2222`（SSH）、`1111`（rpcbind）、`2049`（共用埠 mountd/NFS）及所有 FTP 被動資料埠轉送至伺服器。

依前節透過 TCP `2625` 提供一次性 `tester` 密碼後，以 `-e networkFixture true` **分別執行**：

- `NetworkIntegrationTest#ftp`
- `NetworkIntegrationTest#sftp`
- `NetworkIntegrationTest#nfs`
- `NetworkBrowserTest#browseNetworkLocationsAndConfirmFirstSftpConnection`

同時提供 Samba（`1446`）、FTP 與 SFTP 時，加上 `-e rememberedPasswords true` 執行 `NetworkBrowserTest#rememberAndForgetPasswordsOnAllThreeProtocols`，驗證重連與取消記住密碼。自動接受主機金鑰指紋僅適用隔離測試伺服器。

三種協定亦會透過 Android 代理檔案描述元驗證跳讀與撤銷授權。另可準備未啟用 `REST`、`MLST`、`MLSD` 的匿名 FTP（根目錄放 `Library.zip` 與內容為 `Ferro Commander` 無換行的 `Example.txt`），以 `-e basicFtpPort <port>` 執行 `NetworkIntegrationTest#ftpWithoutRestartOrMachineListings`，確認傳統 `LIST`、循序下載及不嘗試整包下載 ZIP。

## 選用的 OpenSSH 私鑰測試

於隔離的 Linux 測試虛擬機準備 OpenSSH、OpenSSL、Python `cryptography` 與乾淨模擬器，安裝 Debug 與 AndroidTest APK（需要 `root`、自根目錄起由 root 擁有且其他使用者不可寫的工作目錄、`nobody` 帳號與 `/run/sshd`）：

```sh
for port in 2622 2623 2624; do adb reverse tcp:$port tcp:$port; done
python3 tools/ssh_key_fixture.py adb shell am instrument -w -e sshKeyFixture true \
  -e class dev.ferro.commander.SftpKeyTest,dev.ferro.commander.SavedLoginTest \
  dev.ferro.commander.test/androidx.test.runner.AndroidJUnitRunner
```

兩個不同主機金鑰的唯讀 SFTP 伺服器會搭配記憶體私鑰進行測試。亦可於已設鎖屏的裝置對 `SavedLoginTest` 依序以 `-e lockPhase create`、`cancel`、`restart`（每次間強制停止 App）驗證生物辨識／鎖屏驗證流程。

## 大型 ZIP 讀取量測

在空目錄執行 [tools/create_zip_fixture.py](../../tools/create_zip_fixture.py) 產生約 512 MiB 的 `Library.zip`（文字檔在前、大型 `Stored` 檔案在後），放入測試用 `Public` 共享根目錄。假設已轉送 `1446` 埠：

```sh
adb shell am instrument -w -e zipPort 1446 \
  -e class dev.ferro.commander.RemoteZipTest \
  dev.ferro.commander.test/androidx.test.runner.AndroidJUnitRunner
```

`RemoteZipTest` 禁止整包循序讀取，統計列目錄與開啟 `Samples/Tiny.txt` 時 SMB 實際回傳的位元組數（Android 11 實測 536,879,811 B 壓縮檔：索引 325 B、讀取文字檔 101 B，含 SMB 封裝合計 3,984 B）。以相同 `-e zipPort` 執行 `ArchiveOpenTest` 與 `ArchiveBrowserTest`，可驗證大型 `Stored` 非連續讀取、單一 `Deflate` 暫存、圖片預覽與取消解壓。

於支援稀疏檔與 64 位元 zlib 的 Linux 測試目錄直接在共享內執行 [tools/create_big_zip.py](../../tools/create_big_zip.py)，建立含 5 GiB `Stored` 記錄檔的 20 GiB 稀疏 ZIP64 `Big.zip`（勿跨檔案系統複製以免展開稀疏檔）。與 `Library.zip` 置於同一共享後，帶入 `-e zipPort` 與 `-e largeZipPort` 執行 `ArchiveBrowserTest` 與 `LargeFileTest`，驗證跳至檔尾、回捲、十六進位檢視、跨程序代理 FD 傳輸、撤銷授權與斷線處理。

## 實測驗證紀錄

- [網路連線與憑證驗證](../plans/20261231_connections/verification.md)
- [大檔與壓縮檔驗證](../plans/20261231_large-files/verification.md)
- [多國語系、主題與設定頁驗證](../plans/20270101_i18n/verification.md)

---

返回 [README](../../README.zh-TW.md) · 延伸閱讀：[自行建置指南](building.md)
