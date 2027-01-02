# Ferro Commander 待辦事項

## 遠端檔案串流開啟

已接上 Samba、NFSv3、SFTP、支援定位的 FTP 與可定位 ZIP 項目的唯讀串流。v1.6 加入預先讀取、自動重連與背景播放。起播、進度拖曳、斷線與背景播放已有自動測試，結果見 [v1.5.1](docs/plans/20270102_large-file-tests/verification.md) 與 [v1.6](docs/plans/20270102_streaming-reliability/verification.md) 的驗證紀錄。

後續需以[手機試用清單](docs/plans/20270102_streaming-reliability/device-trial.md)驗證 VLC 等第三方播放器、實體手機與真正的 NAS。

### 操作流程

- [x] 來源和檔案支援按位置讀取時，在開啟對話框提供「串流開啟」、「下載後開啟」、「取消」。避免讓檔案大小門檻隱藏影音的串流選項。
- [x] 顯示檔名、檔案大小及本機剩餘空間。空間不足時停用「下載後開啟」，仍可選擇可用的串流模式。
- [x] 不支援按位置讀取時沿用現有下載流程。播放程式無法使用串流 URI 時，詢問是否改為下載，重新檢查警告門檻與可用空間。
- [x] 保留目前的多檔分享流程，讓接收端可在連線關閉後讀取完整副本。

### 儲存介面

- [x] 在核心層以選用介面表達按位置讀取的能力。使用既有的 `Location`，讓來源自行管理協定控制代碼、逾時、憑證與取消。既有的 `Storage.read` 繼續服務循序複製與壓縮。
- [x] `Storage.canSeek` 和 `Storage.openReader` 依項目提供 `RangeReader`。長度和位移使用 64 位元。`readAt` 回傳實際位元組數，檔尾回傳 -1，Android 回呼將檔尾換成 0。`seek` 可調整循序讀取位置。
- [ ] 為無法直接定位的壓縮方式評估有上限的解壓索引。現在只暫存使用者選取的項目。
- [x] NFSv3 和 SFTP 直接指定位移讀取。FTP 檢查伺服器是否宣告 `REST STREAM`，不支援時只提供下載。
- [x] 拖曳進度後取消過期的預讀。採用有容量上限的分段快取，限制同時開啟的控制代碼數量。讀取期間偵測到遠端檔案被替換或截短時，停止並提示重新開啟。

### Android 播放流程

- [x] 在唯讀 ContentProvider 使用 [StorageManager.openProxyFileDescriptor](https://developer.android.com/reference/android/os/storage/StorageManager#openProxyFileDescriptor(int,%20android.os.ProxyFileDescriptorCallback,%20android.os.Handler)) 和 [ProxyFileDescriptorCallback](https://developer.android.com/reference/android/os/ProxyFileDescriptorCallback) 建立可定位的唯讀檔案描述元。
- [x] 使用專屬背景 Handler。由 `onGetSize` 回報檔案長度，`onRead` 依播放器要求的 offset 和 size 讀取，`onRelease` 釋放讀取器、快取與連線使用權。將 I/O 失敗對應為適當的系統錯誤。
- [x] URI 僅授權所選項目的讀取權，避免帶入登入資料。將播放連線生命週期與窗格分開，處理外部播放、Activity 重建、背景執行、手動中斷、網路變更及接收端提前關閉。

### 驗收

- [x] 單元測試涵蓋跨區塊讀取、非連續位移、短讀、檔尾、超過 4 GiB 的位移、取消及資源回收。
- [x] 以隔離的 Samba 測試共享驗證兩種 SMB 版本，使用合成影音測試起播、暫停、拖曳、反覆跳轉、斷線、伺服器檔案異動與空間不足。
- [x] 在 Android 11 和 16 的虛擬裝置測試外部播放器與縮減後的 APK。確認開始播放或拖曳時只傳輸需要的區段，未建立完整檔案快取，關閉後釋放所有控制代碼。
- [ ] 在實體手機以 VLC 等第三方播放器播放真正的 NAS 上的影片。
