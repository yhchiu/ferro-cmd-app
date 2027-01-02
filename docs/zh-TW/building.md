[English](../building.md) | 繁體中文

# 自行建置指南

一般使用者建議直接前往 [GitHub Releases](https://github.com/yhchiu/ferro-cmd-app/releases) 下載已編譯好的 APK 安裝。若要自行從原始碼編譯，請依下列步驟進行。

## 建置需求

- **JDK 17**
- **Android SDK Platform 36**（Android 16）
- **Android SDK Build-Tools 35.0.0**
- 設定環境變數 `ANDROID_HOME`（或使用 Android Studio 開啟專案）

專案隨附的 Gradle Wrapper（`./gradlew`）會自動下載指定版本的 Gradle。

## 取得原始碼

```sh
git clone https://github.com/yhchiu/ferro-cmd-app.git
cd ferro-cmd-app
```

## 建置版本

### 開發測試版（Debug）

```sh
./gradlew assembleDebug
```

輸出位置：`app/build/outputs/apk/debug/app-debug.apk`

安裝至已連線的測試裝置或模擬器：

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### 預覽版（Preview，含 R8 最佳化與資源縮減）

```sh
./gradlew assemblePreview
```

輸出位置：`app/build/outputs/apk/preview/app-preview.apk`

`preview` 版本套用與正式版相同的 R8 最佳化與資源縮減，並使用建置環境的除錯金鑰簽署，適合側載實測。不同建置環境的除錯金鑰可能不同；若需先移除舊版，請務必事先匯出私人空間內的資料。

### 正式發行版（Release）

```sh
./gradlew assembleRelease
```

透過環境變數（`RELEASE_STORE_FILE`、`RELEASE_STORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`）即可直接產出已簽章 APK，或透過 GitHub Actions 自動發布；詳細設定見 [發布流程與 GitHub Actions](releasing.md)。

## 記憶體與建置效能建議

`gradle.properties` 預設採用較保守的記憶體設定（`-Xmx1024m`、單一工作執行緒）以相容低記憶體環境。若在記憶體充裕的主機上編譯，可於命令列覆寫參數而不需修改版控檔案：

```sh
./gradlew -Dorg.gradle.jvmargs=-Xmx4096m --max-workers=4 assembleDebug
```

## 測試與架構文件

- 單元測試、Lint、Compose 裝置測試與選用網路／ZIP 整合夾具：見 [測試與驗證指南](testing.md)。
- 架構決策紀錄（ADR）：
  - [ADR 0001 — 以儲存來源隔離檔案操作](../adr/0001-storage.md)
  - [ADR 0002 — 可疊加的儲存來源與按需讀取](../adr/0002-archive-vfs.md)
  - [ADR 0003 — 多國語系、錯誤代碼與文字解析架構](../adr/0003-i18n-and-errors.md)
  - [ADR 0004 — Material 3 主題系統與擴充契約](../adr/0004-theme-system.md)
  - [ADR 0005 — 自動重連與記憶體中的登入資料](../adr/0005-connection-lifecycle.md)
  - [ADR 0006 — 離開畫面後繼續播放與傳輸](../adr/0006-background-work.md)

---

返回 [README](../../README.zh-TW.md) · 下一步：[測試與驗證指南](testing.md)
