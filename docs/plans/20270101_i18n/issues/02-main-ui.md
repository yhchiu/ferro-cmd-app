# 02　主畫面與檔案操作

`Browser`、`MainActivity`、`Dialogs`、`ConflictDialog`、`SelectionDialog`、`FileListDialog`、`FileViewer`、`TextEditor`、`ImagePreview`、`DownloadDialog`、`Design`、`StreamFiles`、`AndroidStorage` 共 293 處字串改用資源，包含圖示的 `contentDescription`。

日期依語言格式顯示，「今天」、「日期不明」、「時間不明」改用資源。產生清單的預設檔名「清單.txt」依語言提供。含數量的文字改用 plurals。

## 驗收

白名單移除上述檔案。在 en-XA 偽語系逐一開啟主畫面、選單和對話框，沒有漏抽或截斷。`BrowserTest`、`ArchiveBrowserTest`、`DownloadDialogTest`、`PictureTest` 等裝置測試在英文和繁中各通過一次。
