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

## 操作限制

- **永久刪除：** 刪除本機或遠端項目會直接移除，**沒有資源回收筒**。
- **前景執行傳輸：** 長時間傳輸期間請保持 App 開啟。傳輸可隨時取消，已完成的項目會保留；若程序遭系統終止，不會自動續傳。
- **儲存層擴充：** 本機、壓縮檔與遠端儲存來源的抽象設計見 [ADR 0001](../adr/0001-storage.md)。

---

返回 [README](../../README.zh-TW.md) · 延伸閱讀：[網路儲存](network-storage.md) · [大檔與空間管理](large-files.md) · [ADR 0001（儲存介面決策）](../adr/0001-storage.md)
