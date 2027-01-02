[English](README.md) | 繁體中文

# Ferro Commander

以 Kotlin 與 Jetpack Compose 開發的雙窗格 Android 檔案管理員。免下載到手機即可直接在 **Samba（SMB 2/3）、SFTP、NFSv3 與 FTP** 網路檔案系統上串流播放影片、開啟大檔及瀏覽 ZIP 壓縮檔，並整合批次重新命名、多國語系與可自訂的 Material 3 主題系統。

支援 **Android 11（API 30）**以上版本，目標平台為 Android 16（API 36）。

## 畫面預覽

<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/screenshots/browser-light.png" alt="淺色 Ferro 綠雙窗格瀏覽介面" width="220" /><br />
      <sub>雙窗格瀏覽（淺色 · Ferro 綠）</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/browser-dark-zh-tw.png" alt="深色海洋藍繁體中文瀏覽介面" width="220" /><br />
      <sub>深色模式 · 海洋藍（繁體中文）</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/settings-theme-light.png" alt="設定頁面與即時主題預覽" width="220" /><br />
      <sub>設定頁面與即時主題預覽</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/settings-oled-zh-tw.png" alt="OLED 純黑紫羅蘭設定畫面" width="220" /><br />
      <sub>OLED 純黑 · 紫羅蘭</sub>
    </td>
  </tr>
</table>

<p align="center">
  <img src="docs/screenshots/browser-dual-pane-wide.png" alt="寬螢幕（680dp 以上）並排雙窗格畫面" width="760" /><br />
  <sub>平板與橫向寬螢幕（680 dp 以上）自動並排顯示雙窗格</sub>
</p>

## 特色

### 免下載直接串流遠端檔案與壓縮檔

多數 Android 檔案管理員在開啟遠端影片或大檔時，往往需先下載到手機暫存或額外架設本機 HTTP 伺服器；Ferro Commander 直接透過 **Android 原生可定位代理檔案描述元（`openProxyFileDescriptor`）** 按需串流讀取，帶來接近本機檔案的操作體驗：

- **免等待下載、隨點即開：** 直接在 **Samba（SMB 2/3）**、**SFTP**、**NFSv3**、支援 **`REST STREAM` 的 FTP**，甚至遠端 **ZIP／ZIP64 內的未壓縮（`Stored`）項目** 上串流播放影音、檢視文件或開啟數 GB 大檔，不需先將整份檔案下載至手機。
- **真正 64 位元隨機定位（Seek）：** 在外部播放器中自由拖曳影片進度條、在內建分頁檢視器中秒跳數 GB 紀錄檔檔尾，或在遠端巨型 ZIP 中只下載中央目錄與所需區段即可讀取檔案，不佔用額外空間也無需本機 HTTP 代理。
- **手機空間不足也能看：** 串流模式不需預留完整檔案的本機容量，即使手機容量不足以容納整部影片，「串流開啟」依然可用；若接收端 App 不支援串流，也能一鍵改選「下載後開啟」（附可自訂大小的下載警告門檻）。
- **單檔唯讀授權、斷線即時撤銷：** 每次串流皆簽發短效、單一檔案且不含任何連線憑證或伺服器路徑的唯讀 URI，中斷連線時立即撤銷存取權。
- **離開後繼續執行：** 預先讀取減少網路延遲的影響，短暫斷線後自動重新連線。使用其他程式時，播放、複製與下載都會繼續，並可從通知停止。

### 核心功能

- **雙窗格操作：** 獨立的 A／B 工作窗格，手機支援左右滑動切換，寬度達 680 dp 時自動並排顯示，兩側各自保留瀏覽歷程與書籤。
- **內建多種網路協定：** 原生整合 **Samba（SMB 2/3）**、**SFTP**（密碼與 OpenSSH／PEM 私鑰）、**FTP** 與 **NFSv3**（無需 root 或額外外掛），搭配 Android Keystore AES-GCM 憑證加密與選用生物辨識／螢幕鎖定驗證。
- **按需讀取 ZIP 壓縮檔：** 直接瀏覽本機或遠端共享上的 ZIP／ZIP64（含最多 3 層巢狀 `Stored` 壓縮檔），不需整包解壓；支援選擇性解壓、全部解壓、建立 ZIP、記憶體內預覽與完整性 CRC 驗證。
- **進階檔案工具：** 萬用字元條件選取與歷程、同名衝突細粒度決策、檔案清單匯出、內建 UTF-8 文字編輯器（上限 1 MiB）、支援數 GB 大檔的分頁 UTF-8／十六進位檢視器，以及具即時預覽、EXIF 日期、正規表示式取代、預設與復原功能的**批次重新命名**工具。
- **Material 3 主題系統：** 外觀模式（**跟隨系統**、**淺色**、**深色**、**OLED 純黑**）與主題配色（**Ferro 綠**、**海洋藍**、**石墨灰**、**紫羅蘭**、**琥珀橘**，以及 Android 12+ **Material You** 動態配色）獨立設定，並提供即時預覽。
- **多國語系介面：** 支援**繁體中文**、**簡體中文**與**英文**，可跟隨系統或獨立切換 App 語言，日期、時間與數字格式自動配合語系。
- **重視隱私：** 無需授權「所有檔案存取權」即可在私人空間與網路共享下使用；授權後可管理共用儲存空間與外部儲存卷。

## 安裝方式

### 從 GitHub Releases 下載（建議）

1. 前往 [**GitHub Releases**](https://github.com/yhchiu/ferro-cmd-app/releases) 頁面。
2. 於 Android 裝置（Android 11 / API 30 以上）下載最新版本的 `.apk` 安裝檔。
3. 點擊已下載的 APK，並依系統提示允許安裝即可完成。

> 若想自行從原始碼編譯，請參閱 [自行建置指南](docs/zh-TW/building.md)。

## 使用方法

- **切換窗格與儲存位置：** 點選頂部 **A** 或 **B**（或在手機上於清單區左右滑動）切換工作窗格，下拉清單可重新整理。點目前窗格標頭或底部「位置」可切換本機空間或遠端共享。
- **瀏覽與書籤：** 點資料夾進入、點路徑列返回任一層，點星號可將目前目錄加入書籤。
- **多選與跨窗格傳輸：** 長按項目或點清單左側圖示進入多選模式；點「全選」或「進階選取」可依文字或 `*` 萬用字元（例如 `*.txt`、`IMG*2027*`）篩選檔案或資料夾。點「複製」或「移動」會自動切至另一窗格，確認目的地後按「貼到這裡」（按 `×` 可取消並回到來源）。
- **遠端串流開啟與播放：** 在 Samba、SFTP、NFSv3、支援定位的 FTP 或 ZIP 內 `Stored` 項目直接點擊影音或文件，選「串流開啟」即可於偏好的播放器或檢視器即時開啟，不需下載至手機（若接收端需要本機副本，可由項目旁的 `⋮` 選「下載後開啟」）。
- **新增、編輯與批次工具：** 按右下角 `+` 可新增資料夾、建立空白檔案或從系統選擇器匯入。點選 UTF-8 文字檔（上限 1 MiB）可直接編輯、儲存或另存新檔。多選後點「更多」可建立 ZIP、產生清單或開啟「批次重新命名」。**刪除會永久移除檔案，沒有資源回收筒。**
- **檢視、搜尋與設定：** 可切換清單／格狀檢視、依名稱／日期／大小／類型排序，並支援含子資料夾的檔名與文字內容搜尋。從右上角 **更多選項（⋮）→ 設定** 可統一調整外觀模式、主題配色、語言、隱藏檔案、檔名顯示行數（1–5 行）、下載警告門檻、分享快取與檔案存取權限。

## 文件索引

各功能詳解、開發建置與架構設計皆依主題分列於 `docs/` 目錄：

| 主題 | 繁體中文 | English |
| --- | --- | --- |
| 網路儲存、憑證與遠端串流 | [docs/zh-TW/network-storage.md](docs/zh-TW/network-storage.md) | [docs/network-storage.md](docs/network-storage.md) |
| ZIP 壓縮檔 | [docs/zh-TW/zip-archives.md](docs/zh-TW/zip-archives.md) | [docs/zip-archives.md](docs/zip-archives.md) |
| 大檔、分頁檢視與空間管理 | [docs/zh-TW/large-files.md](docs/zh-TW/large-files.md) | [docs/large-files.md](docs/large-files.md) |
| 批次重新命名 | [docs/zh-TW/batch-rename.md](docs/zh-TW/batch-rename.md) | [docs/batch-rename.md](docs/batch-rename.md) |
| 多國語系與主題系統 | [docs/zh-TW/themes-and-localization.md](docs/zh-TW/themes-and-localization.md) | [docs/themes-and-localization.md](docs/themes-and-localization.md) |
| 儲存範圍、權限與限制 | [docs/zh-TW/storage-and-permissions.md](docs/zh-TW/storage-and-permissions.md) | [docs/storage-and-permissions.md](docs/storage-and-permissions.md) |
| 自行建置指南 | [docs/zh-TW/building.md](docs/zh-TW/building.md) | [docs/building.md](docs/building.md) |
| 測試與整合驗證指南 | [docs/zh-TW/testing.md](docs/zh-TW/testing.md) | [docs/testing.md](docs/testing.md) |
| 發布流程與 GitHub Actions | [docs/zh-TW/releasing.md](docs/zh-TW/releasing.md) | [docs/releasing.md](docs/releasing.md) |

- **架構決策紀錄（ADR）：** [0001 儲存介面](docs/adr/0001-storage.md) · [0002 壓縮檔與按需讀取](docs/adr/0002-archive-vfs.md) · [0003 多國語系與錯誤代碼](docs/adr/0003-i18n-and-errors.md) · [0004 主題系統](docs/adr/0004-theme-system.md)
- **後續計畫與串流待辦：** [TODO.md](TODO.md)

## 授權條款

Copyright (C) Yu-Hsiung Chiu

Ferro Commander 為自由軟體，依自由軟體基金會發布的 **GNU 通用公共授權條款第 3 版（GNU General Public License v3.0）** 或（由您選擇）任何後續版本授權。

完整條文請參閱 [LICENSE](LICENSE)。
