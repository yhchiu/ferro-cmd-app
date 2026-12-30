# Ferro Commander 待辦事項

## 遠端檔案串流開啟

目前外部 App 透過唯讀 URI 開啟下載到私人快取的完整副本。下一步先支援 Samba 影音播放，讓使用者能在完整下載前開始播放，並可向前或向後拖曳進度。

### 操作流程

- [ ] 來源和檔案支援按位置讀取時，在開啟對話框提供「串流開啟」、「下載後開啟」、「取消」。避免讓檔案大小門檻隱藏影音的串流選項。
- [ ] 顯示檔名、檔案大小及本機剩餘空間。空間不足時停用「下載後開啟」，仍可選擇可用的串流模式。
- [ ] 不支援按位置讀取時沿用現有下載流程。播放程式無法使用串流 URI 時，詢問是否改為下載，重新檢查警告門檻與可用空間。
- [ ] 保留目前的多檔分享流程，讓接收端可在連線關閉後讀取完整副本。

### 儲存介面

- [ ] 在核心層以選用介面表達按位置讀取的能力。使用既有的 `Location`，讓來源自行管理協定控制代碼、逾時、憑證與取消。既有的 `Storage.read` 繼續服務循序複製與壓縮。
- [ ] 參考以下介面草案，讀取位置及檔案長度使用 64 位元。讀到檔尾回傳 0，短讀回傳實際位元組數，連線失敗與檔尾必須能明確區分。

```kotlin
interface RangeReadableStorage : Storage {
    fun openReader(file: Location): RangeReader
}

interface RangeReader : java.io.Closeable {
    val size: Long
    fun readAt(offset: Long, buffer: ByteArray, length: Int): Int
}
```

- [ ] 先實作 SMB，再分別處理 NFS、SFTP 和 FTP。逐一確認來源與伺服器是否支援指定位移讀取。FTP 需檢查伺服器能否從指定位置重新開始傳輸，無法可靠定位時只提供下載。
- [ ] 拖曳進度後取消過期的預讀。採用有容量上限的分段快取，限制同時開啟的控制代碼數量。讀取期間偵測到遠端檔案被替換或截短時，停止並提示重新開啟。

### Android 播放流程

- [ ] 在唯讀 ContentProvider 使用 [StorageManager.openProxyFileDescriptor](https://developer.android.com/reference/android/os/storage/StorageManager#openProxyFileDescriptor(int,%20android.os.ProxyFileDescriptorCallback,%20android.os.Handler)) 和 [ProxyFileDescriptorCallback](https://developer.android.com/reference/android/os/ProxyFileDescriptorCallback) 建立可定位的唯讀檔案描述元。
- [ ] 使用專屬背景 Handler。由 `onGetSize` 回報檔案長度，`onRead` 依播放器要求的 offset 和 size 讀取，`onRelease` 釋放讀取器、快取與連線使用權。將 I/O 失敗對應為適當的系統錯誤。
- [ ] URI 僅授權所選項目的讀取權，避免帶入登入資料。將播放連線生命週期與窗格分開，處理外部播放、Activity 重建、背景執行、手動中斷、網路變更及接收端提前關閉。

### 驗收

- [ ] 單元測試涵蓋跨區塊讀取、非連續位移、短讀、檔尾、超過 4 GiB 的位移、取消及資源回收。
- [ ] 以隔離的 Samba 測試共享驗證兩種 SMB 版本，使用合成影音測試起播、暫停、拖曳、反覆跳轉、斷線、伺服器檔案異動與空間不足。
- [ ] 在 Android 11 和 16 實測外部播放器與縮減後的 APK。確認開始播放或拖曳時只傳輸需要的區段，未建立完整檔案快取，關閉後釋放所有控制代碼。
