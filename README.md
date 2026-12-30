# Ferro Commander

以 Kotlin 和 Jetpack Compose 開發的繁體中文雙窗格 Android 檔案管理員。支援 Android 11（API 30）以上版本，目標平台為 Android 16（API 36）。

## 操作

- 點選 A 或 B 切換工作位置。寬度達 680 dp 時，兩個窗格並排顯示。點目前窗格的標頭或底部「位置」可切換儲存空間。
- 點資料夾進入，點路徑返回任一層。星號可將目前目錄加入書籤，兩個窗格各自保留本次瀏覽歷程。
- 長按項目或在清單中點圖示即可多選。選「複製」或「移動」會切換到另一窗格，確認目的資料夾後再按「貼到這裡」。遇到同名項目時會停止，已完成的項目會保留。
- 按「＋」新增資料夾、建立空白檔案或從系統選擇器匯入。個別項目的選單提供重新命名、詳細資訊、分享、壓縮等操作。**刪除會永久移除檔案，沒有資源回收筒。**
- 可切換清單與格狀檢視，依名稱、日期、大小或類型排序，並顯示隱藏檔案。搜尋會包含子資料夾，可選擇同時比對常見文字檔的內容。無法讀取的子資料夾會略過。
- 點選 UTF-8 文字檔可編輯、儲存或另存新檔，大小上限 1 MiB。儲存前會比對原文，偵測到變更就保留編輯內容並提示另存。
- 點 ZIP 檔解壓至新資料夾。可多選檔案和資料夾建立 ZIP。每次最多 10,000 個項目、64 層目錄，解壓總量上限 2 GiB。不支援加密 ZIP、RAR 或符號連結。

## 儲存範圍與限制

不授權也能操作私人空間或匯入檔案。**清除應用程式資料或解除安裝時，私人空間會一併刪除。** 務必先將要保留的檔案移到共用儲存空間。

透過「允許檔案存取」前往 Android 設定，授權後可管理共用儲存空間與系統掛載的可用儲存卷。Android 仍會限制其他 App 的私人資料。上架 Google Play 前須處理[所有檔案存取權的申報與審查](https://developer.android.com/training/data-storage/manage-all-files)。開啟與分享檔案只提供個別唯讀 URI。

長時間傳輸期間請保持 App 開啟。傳輸可取消，完成的項目不會回復，程序終止後不會自動續傳。此版本提供本機檔案管理，尚未實作 Samba、NFS、FTP、SFTP 等網路連線。擴充方式見[儲存介面決策](docs/adr/0001-storage.md)。

## 建置與驗證

使用 JDK 17、Android SDK Platform 36、Build Tools 35.0.0，並設定 `ANDROID_HOME` 或由 Android Studio 開啟專案。Gradle Wrapper 會下載指定版本的 Gradle。

```sh
./gradlew assembleDebug
./gradlew testDebugUnitTest lintDebug
./gradlew connectedDebugAndroidTest
./gradlew assemblePreview testPreviewUnitTest lintPreview
```

開發測試 APK 位於 `app/build/outputs/apk/debug/app-debug.apk`。使用 `adb install -r app/build/outputs/apk/debug/app-debug.apk` 安裝到測試裝置。裝置測試請使用乾淨的手機尺寸模擬器，保持預設未授予所有檔案存取權的狀態，以便驗證私人空間的操作。

預覽版位於 `app/build/outputs/apk/preview/app-preview.apk`，套用與正式版相同的 R8 最佳化和資源縮減，使用建置環境的除錯簽章，適合側載測試。不同環境的除錯金鑰可能不同，若需移除舊版請先匯出私人空間內的資料。正式發行時請另行建置 `assembleRelease` 並使用自己的發行金鑰簽署。

單元測試涵蓋跨來源傳輸、衝突、取消、搜尋、ZIP 邊界與文字儲存。Compose 裝置測試會操作新增、跨窗格貼上、取消與確認刪除，以及文字編輯和 ZIP 往返。
