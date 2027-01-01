# 04　ViewModel 訊息

`notify`、`Work`、`operate`、`report` 及窗格的 `warning` 改用 `UiText`。「已完成$title$suffix」這類拼接改為每種操作一組完整句型，略過數量使用 plurals。`describe()` 改為回傳 `UiText`，`StorageError` 暫時以原始文字顯示，由 05 改成代碼。

## 驗收

白名單移除 `CommanderModel`。英文環境下，複製、移動、刪除、匯入、重新命名、取消及部分略過都顯示完整英文句子。切換語言重建 Activity 後，進行中的工作標題以新語言顯示。
