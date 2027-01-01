# 0002　可疊加的儲存來源與按需讀取

狀態為已採用。

## 需求

遠端 ZIP 索引、影音定位與縮圖需要以不同順序讀取同一個檔案。整個檔案可能大於手機可用空間。清單、排序、搜尋和複製應沿用既有的 `FileStore`。

## 決策

- 保留循序的 `Storage.read`。由 `canSeek(location)` 無 I/O 地回報個別項目的能力。`openReader` 為每位讀取者提供有獨立游標的 `RangeReader`，支援 64 位元定位、指定位移讀取、短讀和有界視窗。關閉視窗會連帶關閉所擁有的上游讀取器。
- 本機使用 `RandomAccessFile`。Samba 以 SMB READ 指定位置與長度，每次上限 64 KiB。NFSv3 與 SFTP 每次最多讀取 32 KiB。FTP 僅在伺服器宣告 `REST STREAM` 時提供定位讀取，以 REST 和 RETR 從指定位移開始傳輸。連續讀取沿用資料連線，跳讀時關閉舊傳輸。FTP 無法指定回傳長度，網路實際傳輸量可能高於應用程式讀取量。
- `ArchiveStorage` 是依附上游 `Storage` 和 `Entry` 的唯讀來源。每種格式實作 `ArchiveFormat` 和 `ArchiveMember`，註冊副檔名、索引解碼及項目讀取方法。格式決定個別項目能否繼續當作下一層的來源。新增 7z、RAR 和 TAR 時須另評估固實壓縮或循序掃描的成本，開始大量處理前應提示並可取消。
- ZIP 依[格式規格](https://pkware.cachefly.net/webdocs/casestudies/APPNOTE.TXT)從檔尾定位中央目錄。索引經路徑、數量與長度檢查後才掛載。只在需要讀取成員時檢查其本機檔頭、範圍及檔名。Stored 項目使用有界視窗。Deflate 使用輸出受限的循序串流，完整讀取檢查長度與 CRC。局部讀取無法驗證未讀區段的 CRC。
- 索引保留在記憶體，不保留開啟的上游檔案。窗格、下一層掛載及待貼上的來源可持有索引。返回原位置後會清除不再使用的掛載，移除上游連線時移除相依掛載。暫時掛載的識別碼不寫入書籤或窗格設定。
- 外部開啟透過 [ProxyFileDescriptorCallback](https://developer.android.com/reference/android/os/ProxyFileDescriptorCallback) 在背景依位移讀取。每個唯讀 URI 對應單一項目，最多保留 16 筆開啟授權，30 分鐘後不再接受以該 URI 新開檔案。已開啟的描述元在接收端關閉時釋放讀取器。中斷共享、結束 App 或程序回收可能終止串流。無法定位、手動下載或分享時，先檢查本機可用空間，再為所選項目建立私人快取。

## 驗證

以單元測試檢查跨 4 GiB 位移、短讀、ZIP 路徑衝突、CRC、解壓大小與巢狀深度。裝置測試透過實際 Samba 共享讀取大型 ZIP，重現方式見 [測試與整合驗證指南](../zh-TW/testing.md#大型-zip-讀取量測)。
