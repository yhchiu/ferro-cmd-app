[English](../storage-and-permissions.md) | 繁體中文

# 儲存範圍、權限與限制

## 私人空間（免授權即可使用）

不授予「所有檔案存取權」也能立即使用 Ferro Commander：

- 可操作 App 的**私人空間**、從系統選擇器匯入檔案、瀏覽 ZIP 壓縮檔，以及連線 Samba、SFTP、FTP 與 NFSv3 伺服器。
- **重要提醒：** **清除應用程式資料或解除安裝時，Android 會一併永久刪除私人空間內的所有檔案。** 欲保留的檔案請務必移至共用儲存空間或遠端伺服器。

## 共用儲存空間與所有檔案存取權

透過 **位置 → 允許檔案存取** 或 **設定 → 儲存空間與權限** 前往 Android 系統設定授予「所有檔案存取權」（`MANAGE_EXTERNAL_STORAGE`）：

- 授權後即可管理內部共用儲存空間與系統掛載的外部儲存卷。
- Android 仍依系統規範限制存取其他 App 的私人目錄（`Android/data`、`Android/obb`）。
- 若需上架 Google Play，請留意 `MANAGE_EXTERNAL_STORAGE` 須依循 [Google Play 所有檔案存取權申報與審查規範](https://developer.android.com/training/data-storage/manage-all-files)。
- 以其他 App 開啟或分享檔案時，僅授予所選單一項目的唯讀 URI 存取權。

## 通知與背景執行

- 其他程式正在讀取 Ferro Commander 提供的檔案，或作業超過 2 秒時，會顯示通知，說明目前的工作並附上停止或取消按鈕。這段期間可以改用其他程式、關閉螢幕或關閉 Ferro Commander 的畫面，播放、複製與下載都會繼續。
- Android 13 以上在第一次需要顯示通知時詢問一次權限。拒絕後功能相同，只是看不到通知。
- 複製期間需要您決定，而您正在使用其他程式時，會以通知提醒。複製會等您回來決定後再繼續。
- Android 15 以上限制 App 每 24 小時最多在背景複製 6 小時。時間用完後會取消作業、清除未完成的檔案並說明原因。播放沒有這個限制。
- 部分廠商比 Android 本身更積極地結束背景中的 App。遇到這種情況時，請在系統設定將 Ferro Commander 排除於電池最佳化之外。

| 權限 | 用途 |
| --- | --- |
| `INTERNET`、`ACCESS_NETWORK_STATE` | 連線到您的伺服器，以及網路恢復時立即重新連線 |
| `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_SPECIAL_USE` | 沒有畫面時，繼續為播放器等其他程式讀取檔案 |
| `FOREGROUND_SERVICE_DATA_SYNC`、`WAKE_LOCK` | 沒有畫面時完成複製與下載 |
| `POST_NOTIFICATIONS` | 上述通知（選用） |
| `USE_BIOMETRIC` | 解鎖已儲存的登入資料（選用） |
| `MANAGE_EXTERNAL_STORAGE` | 共用儲存空間（選用，見上文） |

上架 Google Play 時需要說明 `SPECIAL_USE` 服務的用途，[Manifest](../../app/src/main/AndroidManifest.xml) 內已有說明文字。

## 操作限制

- **永久刪除：** 刪除本機或遠端項目會直接移除，**沒有資源回收筒**。
- **傳輸：** 可隨時取消，已完成的項目會保留。程序遭終止時不會自動續傳，例如「強制停止」或手機重新開機。
- **儲存層擴充：** 本機、壓縮檔與遠端儲存來源的抽象設計見 [ADR 0001](../adr/0001-storage.md)，沒有畫面時的執行方式見 [ADR 0006](../adr/0006-background-work.md)。

---

返回 [README](../../README.zh-TW.md) · 延伸閱讀：[網路儲存](network-storage.md) · [大檔與空間管理](large-files.md) · [ADR 0001（儲存介面決策）](../adr/0001-storage.md)
