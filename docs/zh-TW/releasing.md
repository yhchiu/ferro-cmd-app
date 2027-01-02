[English](../releasing.md) | 繁體中文

# 發布流程與 GitHub Actions

Ferro Commander 透過 [`.github/workflows/release.yml`](../../.github/workflows/release.yml) 自動建置、驗證並發布已簽章的 Release APK。推送版本標籤（`v*`）時會自動觸發，也可從 GitHub Actions 手動執行。

## 初次設定

### 1. 產生發行簽章金鑰庫（Keystore）

在本機安全環境建立 PKCS12 簽章金鑰庫：

```sh
keytool -genkeypair -v \
  -keystore ferro-release.p12 \
  -storetype PKCS12 \
  -keyalg RSA -keysize 4096 -validity 10000 \
  -alias ferro-commander
```

> **重要：** 請將 `ferro-release.p12` 與密碼妥善離線備份（例如密碼管理器或加密備份），切勿提交至 Git。若遺失簽章金鑰，既有使用者將無法直接覆蓋升級後續版本。

將金鑰庫轉為單行 Base64 字串：

```sh
# Linux
base64 -w 0 ferro-release.p12

# macOS
base64 -i ferro-release.p12 | tr -d '\n'
```

### 2. 設定 GitHub Repository Secrets

前往 GitHub 儲存庫的 **Settings → Secrets and variables → Actions → New repository secret**，新增以下四項 Secret：

| Secret 名稱 | 內容 |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | 單行 Base64 編碼的金鑰庫檔案內容（`.p12` 或 `.jks`） |
| `ANDROID_KEYSTORE_PASSWORD` | 金鑰庫密碼 |
| `ANDROID_KEY_ALIAS` | 金鑰別名（例如 `ferro-commander`） |
| `ANDROID_KEY_PASSWORD` | 金鑰密碼（PKCS12 格式與金鑰庫密碼相同） |

## 執行版本發布

1. 更新 [`app/build.gradle.kts`](../../app/build.gradle.kts) 的 `versionCode`（嚴格遞增整數）與 `versionName`（語意化版本，例如 `"1.5.0"`）。
2. 提交並推送版本更新至 `master`。
3. 建立與 `v<versionName>` 一致的附註標籤並推送：

```sh
git tag -a v1.5.0 -m "Release v1.5.0"
git push origin v1.5.0
```

### 預覽版與手動草稿發布

- **Pre-release：** 標籤名稱含連字號（例如 `v1.6.0-rc.1`、`v1.6.0-beta.1`，且與 `versionName` 相符）時，Workflow 會自動將該次發布標記為 **Pre-release**。
- **手動／草稿執行：** 可於 **Actions → Release → Run workflow** 指定既有標籤（例如 `v1.5.0`），並選擇是否勾選 **draft** 先建立草稿檢閱後再公開。若該標籤的 Release 已存在，將自動覆蓋更新附件檔案。

## Workflow 自動驗證步驟

在發布 GitHub Release 之前，Workflow 會自動執行以下檢查：

1. 在 Android 16 模擬器以真正的伺服器測試縮減後的 App（見[測試指南](testing.md#縮減後的-app)）。
2. 驗證 Git 標籤格式與 `app/build.gradle.kts` 的 `v<versionName>` 一致，並確認四項簽章 Secret 皆已設定。
3. 校驗 `gradle/wrapper/gradle-wrapper.jar` 完整性（`validate-wrappers: true`）。
4. 執行 `testReleaseUnitTest`、`lintRelease` 與啟用 R8 最佳化及資源縮減的已簽章 `assembleRelease`（APK 簽章方案 v2 與 v3）。
5. 使用 `apksigner verify --verbose` 驗證簽章，並以 `aapt2` 確認多語系資源（`b+zh+Hant`、`b+zh+Hans` 與 `localeConfig`）未遭誤刪。
6. 產出 `FerroCommander-<tag>.apk` 與 `FerroCommander-<tag>.apk.sha256`，無論成敗均立即刪除暫存金鑰庫（`if: always()`），並建立附帶安裝說明、SHA-256 校驗碼與自動變更紀錄的 GitHub Release。

`v1.5.1` 之前的標籤沒有這項測試。需要重新建置舊標籤時，請在 **Run workflow** 對話框的 **Use workflow from** 選擇該標籤，改用它自己的流程。

## 本機簽章編譯

若需於本機編譯已簽章的正式版 APK，請設定以下四個環境變數：

```sh
RELEASE_STORE_FILE=/path/to/ferro-release.p12 \
RELEASE_STORE_PASSWORD='...' \
RELEASE_KEY_ALIAS='ferro-commander' \
RELEASE_KEY_PASSWORD='...' \
  ./gradlew assembleRelease
```

未設定環境變數時，`./gradlew assembleRelease` 會自動退回產出未簽章的 `app-release-unsigned.apk`。

## 驗證下載的 APK

```sh
sha256sum -c FerroCommander-v1.5.0.apk.sha256
```

---

返回 [README](../../README.zh-TW.md) · 延伸閱讀：[自行建置指南](building.md) · [測試與整合驗證指南](testing.md)
